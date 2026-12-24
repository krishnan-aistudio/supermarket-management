FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY pom.xml .
# Tells Maven to try again when the download server has a short problem.
COPY .mvn .mvn
RUN mvn -B -q dependency:go-offline
COPY src ./src
# Tests need Docker, so they run in CI before this image is built.
RUN mvn -B -q package -DskipTests \
    && java -Djarmode=tools -jar target/supermarket-backend.jar extract --layers --launcher --destination layers

FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S app && adduser -S app -G app
WORKDIR /app
# Ordered from least to most often changed, so most releases push only the last, small layer.
COPY --from=build /build/layers/dependencies/ ./
COPY --from=build /build/layers/spring-boot-loader/ ./
COPY --from=build /build/layers/snapshot-dependencies/ ./
COPY --from=build /build/layers/application/ ./
# Where pictures go while MEDIA_STORAGE is "local".
RUN mkdir media && chown app:app media
USER app
EXPOSE 8080 8081
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"
HEALTHCHECK --interval=10s --timeout=3s --start-period=60s --retries=5 \
    CMD wget -q -O /dev/null http://localhost:8081/actuator/health/readiness || exit 1
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
