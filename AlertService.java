package com.technova;

import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Natural-language price and weather alerts, evaluated after every live-data refresh. */
@Service
public class AlertService {
    public record Parsed(String metric, String op, double threshold) {}

    private static final Pattern NUM = Pattern.compile("(\\d[\\d,]*(?:\\.\\d+)?)");
    private static final Pattern ABOVE = Pattern.compile("\\b(above|over|exceeds?|crosses|greater than|more than|higher than|rises? to)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern BELOW = Pattern.compile("\\b(below|under|drops? to|falls? to|less than|lower than|beneath)\\b", Pattern.CASE_INSENSITIVE);
    private static final Map<String, String> ALIASES = new LinkedHashMap<>();

    static {
        ALIASES.put("\\b(usd|dollars?)\\b", "usd_inr");
        ALIASES.put("\\b(eur|euros?)\\b", "eur_inr");
        ALIASES.put("\\b(gbp|pounds?)\\b", "gbp_inr");
        ALIASES.put("\\b(btc|bitcoin)\\b", "btc_inr");
        ALIASES.put("\\b(eth|ethereum)\\b", "eth_inr");
    }

    private final AlertRuleRepo rules;
    private final DataPointRepo points;

    public AlertService(AlertRuleRepo rules, DataPointRepo points) {
        this.rules = rules;
        this.points = points;
    }

    /** Pure parsing, kept static so it can be unit tested without a database. */
    static Optional<Parsed> parse(String text, Collection<String> knownMetrics) {
        if (text == null) return Optional.empty();
        String s = text.toLowerCase(Locale.ROOT);
        String metric = null;
        for (Map.Entry<String, String> e : ALIASES.entrySet()) {
            if (Pattern.compile(e.getKey()).matcher(s).find()) { metric = e.getValue(); break; }
        }
        if (metric == null && s.contains("temp")) {
            for (String m : knownMetrics) {
                if (m.startsWith("temp_") && s.contains(m.substring(5).replace('_', ' '))) { metric = m; break; }
            }
        }
        if (metric == null || !knownMetrics.contains(metric)) return Optional.empty();
        String op = "ABOVE";
        Matcher dir = ABOVE.matcher(s);
        if (!dir.find()) {
            dir = BELOW.matcher(s);
            if (!dir.find()) return Optional.empty();
            op = "BELOW";
        }
        Matcher n = NUM.matcher(s);
        if (!n.find(dir.end())) return Optional.empty();
        try {
            return Optional.of(new Parsed(metric, op, Double.parseDouble(n.group(1).replace(",", ""))));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    public Map<String, Object> create(String text) {
        Parsed p = parse(text, points.metrics())
                .orElseThrow(() -> new IllegalArgumentException("I could not understand that alert. Try: alert me when USD/INR goes above 90."));
        AlertRule r = new AlertRule();
        r.metric = p.metric();
        r.op = p.op();
        r.threshold = p.threshold();
        rules.save(r);
        String label = points.findFirstByMetricOrderByTsDesc(p.metric()).map(d -> d.label).orElse(p.metric());
        String msg = "Alert set: " + label + " " + p.op().toLowerCase(Locale.ROOT) + " " + trim(p.threshold())
                + ". I will tell you here as soon as it happens.";
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", r.id);
        out.put("message", msg);
        return out;
    }

    public List<Map<String, Object>> list() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (AlertRule r : rules.findAllByOrderByCreatedAtDesc()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", r.id); m.put("metric", r.metric); m.put("op", r.op); m.put("threshold", r.threshold);
            m.put("active", r.active); m.put("triggeredAt", r.triggeredAt == null ? null : r.triggeredAt.toString());
            out.add(m);
        }
        return out;
    }

    public void delete(long id) { rules.deleteById(id); }

    public long activeCount() { return rules.findByActiveTrue().size(); }

    public void evaluate() {
        for (AlertRule r : rules.findByActiveTrue()) {
            points.findFirstByMetricOrderByTsDesc(r.metric).ifPresent(d -> {
                boolean hit = "ABOVE".equals(r.op) ? d.val >= r.threshold : d.val <= r.threshold;
                if (hit) {
                    r.active = false;
                    r.triggeredAt = Instant.now();
                    r.triggeredValue = d.val;
                    rules.save(r);
                }
            });
        }
    }

    /** Alerts that fired and have not yet been shown to the user. Marks them as delivered. */
    public List<Map<String, Object>> due() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (AlertRule r : rules.findByTriggeredAtIsNotNullAndNotifiedFalse()) {
            String label = points.findFirstByMetricOrderByTsDesc(r.metric).map(d -> d.label).orElse(r.metric);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", r.id);
            m.put("message", "Alert: " + label + " is now " + trim(r.triggeredValue == null ? r.threshold : r.triggeredValue)
                    + " (" + r.op.toLowerCase(Locale.ROOT) + " your " + trim(r.threshold) + " threshold).");
            out.add(m);
            r.notified = true;
            rules.save(r);
        }
        return out;
    }

    private static String trim(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.format(Locale.ENGLISH, "%.2f", v);
    }
}
