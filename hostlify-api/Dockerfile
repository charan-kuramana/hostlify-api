# Production image for the Hostlify API: build with Maven, run on a slim JRE.
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src ./src
RUN mvn -B -q -DskipTests package && cp target/*.jar /app/app.jar

FROM eclipse-temurin:21-jre
ENV TZ=Asia/Kolkata \
    SPRING_PROFILES_ACTIVE=prod \
    JAVA_OPTS="-XX:MaxRAMPercentage=70 -Duser.timezone=Asia/Kolkata"
RUN apt-get update && apt-get install -y --no-install-recommends curl && rm -rf /var/lib/apt/lists/*  && useradd --system --uid 10001 hostlify && mkdir -p /data/uploads /data/aadhaar-certs && chown -R hostlify /data
WORKDIR /app
COPY --from=build /app/app.jar app.jar
USER hostlify
EXPOSE 8090
HEALTHCHECK --interval=30s --timeout=5s --start-period=90s --retries=3 \
  CMD curl -fs http://localhost:8090/actuator/health >/dev/null || exit 1
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar app.jar"]
