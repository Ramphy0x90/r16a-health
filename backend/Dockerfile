# syntax=docker/dockerfile:1.7
# Two stages. The build stage runs the Maven wrapper with the JDK, and the runtime stage has only
# the JRE and the fat jar. The image runs as a numeric non root user, so no passwd entry is needed.
#
# Base images are referenced by tag here. Pin them by digest once the registry check is done:
#   docker buildx imagetools inspect eclipse-temurin:25-jre-alpine

FROM eclipse-temurin:25-jdk-alpine AS build
WORKDIR /src
COPY .mvn .mvn
COPY mvnw pom.xml ./
RUN chmod +x mvnw && ./mvnw -q -B dependency:go-offline
COPY src src
RUN ./mvnw -q -B -DskipTests package \
 && cp target/pulse-backend-*.jar /app.jar

FROM eclipse-temurin:25-jre-alpine
WORKDIR /app
COPY --from=build /app.jar /app/pulse.jar
USER 65532:65532
EXPOSE 8081 8082
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"
ENTRYPOINT ["java", "-jar", "/app/pulse.jar"]
CMD ["serve"]
