FROM maven:3.10.2-eclipse-temurin-27 AS build
WORKDIR /app
COPY pom.xml .
RUN mvn -q -B dependency:go-offline
COPY src ./src
RUN mvn -q -B clean package -DskipTests

FROM eclipse-temurin:17-jre
WORKDIR /app
RUN useradd -r -u 1001 app && mkdir -p /app/data && chown -R app /app
COPY --from=build --chown=app /app/target/technova-ai.jar app.jar
USER app
EXPOSE 8080
# Sized for Render's free plan (512 MB RAM, 0.1 CPU): smaller heap, simple GC, fast-start compiler.
ENTRYPOINT ["java","-XX:MaxRAMPercentage=55","-XX:+UseSerialGC","-XX:TieredStopAtLevel=1","-Xss512k","-jar","app.jar"]
