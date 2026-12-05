package com.technova;

import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Live-data pipeline: on a schedule it pulls exchange rates, crypto prices, weather and news headlines from
 * public APIs into the database. The history powers sparklines, alerts, the daily briefing, and grounding of
 * chat answers in data our own servers fetched (with timestamps).
 */
@Service
public class LiveDataService {
    public record Context(String text, Instant asOf) {}

    private interface Task { void run() throws Exception; }

    private static final Logger log = LoggerFactory.getLogger(LiveDataService.class);
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("d MMM, h:mm a", Locale.ENGLISH).withZone(IST);
    private static final List<String> PRIORITY = List.of("usd_inr", "eur_inr", "gbp_inr", "btc_inr", "eth_inr");
    private static final Pattern FX = Pattern.compile("\\b(usd|dollar|dollars|rupee|rupees|inr|forex|exchange rate|eur|euro|euros|gbp|pound|pounds|currency)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern CRYPTO = Pattern.compile("\\b(bitcoin|btc|ethereum|eth|crypto|cryptocurrency)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern WEATHER = Pattern.compile("\\b(weather|temperature|humidity|humid|forecast|rain|raining)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern NEWS = Pattern.compile("\\b(news|headline|headlines|happening)\\b", Pattern.CASE_INSENSITIVE);

    private final DataPointRepo points;
    private final HeadlineRepo headlines;
    private final StoredAnswerRepo answers;
    private final AlertService alerts;
    private final Http http;
    private final List<String[]> cities = new ArrayList<>();
    private final List<String> feeds;
    private final int retentionDays;

    public LiveDataService(DataPointRepo points, HeadlineRepo headlines, StoredAnswerRepo answers, AlertService alerts, Http http,
                           @Value("${live.cities}") String cityConfig, @Value("${live.news-feeds}") String feedConfig,
                           @Value("${live.retention-days}") int retentionDays) {
        this.points = points; this.headlines = headlines; this.answers = answers; this.alerts = alerts; this.http = http;
        this.retentionDays = retentionDays;
        for (String c : cityConfig.split(",")) {
            String[] p = c.trim().split(":");
            if (p.length == 3) cities.add(new String[]{p[0].trim(), p[1].trim(), p[2].trim()});
        }
        this.feeds = Arrays.stream(feedConfig.split(",")).map(String::trim).filter(s -> s.startsWith("http")).toList();
    }

    /* ---------------- ingestion ---------------- */

    @Scheduled(initialDelayString = "PT5S", fixedDelayString = "${live.refresh}")
    public void refresh() {
        attempt("fx", this::fetchFx);
        attempt("crypto", this::fetchCrypto);
        attempt("weather", this::fetchWeather);
        attempt("news", this::fetchNews);
        try { alerts.evaluate(); } catch (Exception e) { log.warn("Alert evaluation failed: {}", e.toString()); }
    }

    @Scheduled(cron = "0 30 3 * * *")
    @Transactional
    public void purge() {
        long a = points.deleteByTsBefore(Instant.now().minus(retentionDays, ChronoUnit.DAYS));
        long b = headlines.deleteByFetchedAtBefore(Instant.now().minus(7, ChronoUnit.DAYS));
        long c = answers.deleteByCreatedMsLessThan(System.currentTimeMillis() - 7L * 24 * 3600 * 1000);
        log.info("Purged {} data points, {} headlines, {} stored answers", a, b, c);
    }

    private void attempt(String name, Task t) {
        try { t.run(); } catch (Exception e) { log.warn("Live data source '{}' failed: {}", name, e.toString()); }
    }

    private void save(String metric, String label, String unit, double val) {
        if (Double.isFinite(val) && val > -1e12) points.save(new DataPoint(metric, label, unit, val, Instant.now()));
    }

    private void fetchFx() throws Exception {
        JsonNode rates = http.json("https://open.er-api.com/v6/latest/USD").path("rates");
        double inr = rates.path("INR").asDouble(), eur = rates.path("EUR").asDouble(), gbp = rates.path("GBP").asDouble();
        if (inr > 0) save("usd_inr", "USD/INR", "₹", inr);
        if (inr > 0 && eur > 0) save("eur_inr", "EUR/INR", "₹", inr / eur);
        if (inr > 0 && gbp > 0) save("gbp_inr", "GBP/INR", "₹", inr / gbp);
    }

    private void fetchCrypto() throws Exception {
        JsonNode j = http.json("https://api.coingecko.com/api/v3/simple/price?ids=bitcoin,ethereum&vs_currencies=inr");
        double btc = j.path("bitcoin").path("inr").asDouble(), eth = j.path("ethereum").path("inr").asDouble();
        if (btc > 0) save("btc_inr", "Bitcoin", "₹", btc);
        if (eth > 0) save("eth_inr", "Ethereum", "₹", eth);
    }

    private void fetchWeather() {
        for (String[] c : cities) {
            try {
                String url = "https://api.open-meteo.com/v1/forecast?latitude=" + c[1] + "&longitude=" + c[2]
                        + "&current=temperature_2m,relative_humidity_2m&timezone=auto";
                JsonNode cur = http.json(url).path("current");
                if (cur.has("temperature_2m")) save("temp_" + slug(c[0]), c[0] + " temperature", "°C", cur.path("temperature_2m").asDouble());
                if (cur.has("relative_humidity_2m")) save("hum_" + slug(c[0]), c[0] + " humidity", "%", cur.path("relative_humidity_2m").asDouble());
            } catch (Exception e) {
                log.warn("Weather for {} failed: {}", c[0], e.toString());
            }
        }
    }

    private void fetchNews() throws Exception {
        for (String feed : feeds) {
            byte[] xml = http.bytes(feed, 10);
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true); // no XXE
            f.setXIncludeAware(false);
            f.setExpandEntityReferences(false);
            Document doc = f.newDocumentBuilder().parse(new ByteArrayInputStream(xml));
            NodeList items = doc.getElementsByTagName("item");
            int added = 0;
            for (int i = 0; i < items.getLength() && added < 25; i++) {
                Element it = (Element) items.item(i);
                String title = text(it, "title"), link = text(it, "link"), pub = text(it, "pubDate"), src = text(it, "source");
                if (title.isBlank() || !link.startsWith("http") || link.length() > 1000 || headlines.existsByLink(link)) continue;
                Instant when;
                try { when = ZonedDateTime.parse(pub, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant(); } catch (Exception e) { when = Instant.now(); }
                if (src.isBlank()) src = URI.create(feed).getHost();
                headlines.save(new Headline(clip(title, 480), link, clip(src, 190), when, Instant.now()));
                added++;
            }
        }
    }

    private static String text(Element e, String tag) {
        NodeList n = e.getElementsByTagName(tag);
        return n.getLength() == 0 ? "" : n.item(0).getTextContent().trim();
    }

    static String slug(String s) { return s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_").replaceAll("^_|_$", ""); }

    private static String clip(String s, int max) { return s.length() > max ? s.substring(0, max) : s; }

    /* ---------------- reading ---------------- */

    public List<Map<String, Object>> summary() {
        Instant now = Instant.now(), dayAgo = now.minus(24, ChronoUnit.HOURS);
        List<String> metrics = new ArrayList<>(points.metrics());
        metrics.removeIf(m -> m.startsWith("hum_"));
        metrics.sort((a, b) -> {
            int ia = PRIORITY.indexOf(a), ib = PRIORITY.indexOf(b);
            return Integer.compare(ia < 0 ? 99 : ia, ib < 0 ? 99 : ib);
        });
        List<Map<String, Object>> out = new ArrayList<>();
        for (String m : metrics) {
            Optional<DataPoint> last = points.findFirstByMetricOrderByTsDesc(m);
            if (last.isEmpty()) continue;
            List<DataPoint> day = points.findByMetricAndTsAfterOrderByTsAsc(m, dayAgo);
            double base = points.findFirstByMetricAndTsBeforeOrderByTsDesc(m, dayAgo).map(d -> d.val)
                    .orElse(day.isEmpty() ? last.get().val : day.get(0).val);
            double change = base == 0 ? 0 : (last.get().val - base) / base * 100;
            List<Double> spark = new ArrayList<>();
            int step = Math.max(1, day.size() / 24);
            for (int i = 0; i < day.size(); i += step) spark.add(day.get(i).val);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("metric", m); row.put("label", last.get().label); row.put("unit", last.get().unit);
            row.put("value", last.get().val); row.put("changePct", Math.round(change * 100.0) / 100.0);
            row.put("ts", last.get().ts.toString()); row.put("spark", spark);
            out.add(row);
        }
        return out;
    }

    public List<Map<String, Object>> headlineList(int n) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Headline h : headlines.findAllByOrderByPublishedAtDesc(PageRequest.of(0, Math.max(1, Math.min(n, 30))))) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("title", h.title); m.put("link", h.link); m.put("source", h.source); m.put("publishedAt", h.publishedAt.toString());
            out.add(m);
        }
        return out;
    }

    public List<Map<String, Object>> series(String metric, int hours) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (DataPoint d : points.findByMetricAndTsAfterOrderByTsAsc(metric, Instant.now().minus(Math.max(1, Math.min(hours, 720)), ChronoUnit.HOURS))) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("ts", d.ts.toString()); m.put("value", d.val);
            out.add(m);
        }
        return out;
    }

    public long dataPointCount() { return points.count(); }

    public long headlineCount() { return headlines.count(); }

    /** Facts from our own database relevant to the question, or null if the question is not about stored data. */
    public Context context(String question) {
        List<String> wanted = new ArrayList<>();
        if (FX.matcher(question).find()) wanted.addAll(List.of("usd_inr", "eur_inr", "gbp_inr"));
        if (CRYPTO.matcher(question).find()) wanted.addAll(List.of("btc_inr", "eth_inr"));
        if (WEATHER.matcher(question).find()) for (String m : points.metrics()) if (m.startsWith("temp_") || m.startsWith("hum_")) wanted.add(m);
        boolean news = NEWS.matcher(question).find();
        return build(wanted, news ? 8 : 0);
    }

    /** Everything we hold, used for the daily briefing. */
    public Context snapshot() {
        List<String> all = new ArrayList<>(points.metrics());
        all.sort((a, b) -> {
            int ia = PRIORITY.indexOf(a), ib = PRIORITY.indexOf(b);
            return Integer.compare(ia < 0 ? 99 : ia, ib < 0 ? 99 : ib);
        });
        return build(all, 8);
    }

    private Context build(List<String> metrics, int headlineCount) {
        StringBuilder sb = new StringBuilder();
        Instant oldest = null;
        for (String m : metrics) {
            Optional<DataPoint> d = points.findFirstByMetricOrderByTsDesc(m);
            if (d.isEmpty()) continue;
            sb.append("- ").append(d.get().label).append(" = ").append(fmt(d.get().unit, d.get().val))
                    .append(" (as of ").append(STAMP.format(d.get().ts)).append(" IST)\n");
            if (oldest == null || d.get().ts.isBefore(oldest)) oldest = d.get().ts;
        }
        if (headlineCount > 0) {
            List<Headline> hs = headlines.findAllByOrderByPublishedAtDesc(PageRequest.of(0, headlineCount));
            int i = 1;
            for (Headline h : hs) {
                sb.append("- Headline ").append(i++).append(": ").append(h.title).append(" (published ").append(STAMP.format(h.publishedAt)).append(" IST)\n");
                if (oldest == null || h.fetchedAt.isBefore(oldest)) oldest = h.fetchedAt;
            }
        }
        return sb.length() == 0 ? null : new Context(sb.toString(), oldest == null ? Instant.now() : oldest);
    }

    static String fmt(String unit, double v) {
        return switch (unit) {
            case "₹" -> String.format(Locale.ENGLISH, v >= 1000 ? "₹%,.0f" : "₹%.2f", v);
            case "°C" -> String.format(Locale.ENGLISH, "%.1f°C", v);
            case "%" -> String.format(Locale.ENGLISH, "%.0f%%", v);
            default -> String.format(Locale.ENGLISH, "%.2f %s", v, unit);
        };
    }
}
