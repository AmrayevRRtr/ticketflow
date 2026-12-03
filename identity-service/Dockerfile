# syntax=docker/dockerfile:1
FROM maven:3.9.16-eclipse-temurin-21 AS build
WORKDIR /workspace

COPY pom.xml .
COPY common/pom.xml common/pom.xml
COPY gateway/pom.xml gateway/pom.xml
COPY identity-service/pom.xml identity-service/pom.xml
COPY catalog-service/pom.xml catalog-service/pom.xml
COPY booking-service/pom.xml booking-service/pom.xml
COPY payment-service/pom.xml payment-service/pom.xml

COPY common/src common/src
COPY identity-service/src identity-service/src
RUN --mount=type=cache,target=/root/.m2/repository,sharing=locked \
    mvn -B -pl identity-service -am -DskipTests package

FROM eclipse-temurin:21-jre-noble
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --gid 10001 ticketflow \
    && useradd --uid 10001 --gid ticketflow --no-create-home ticketflow
WORKDIR /app

COPY --from=build /workspace/identity-service/target/identity-service.jar /app/ticketflow.jar

USER ticketflow
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/ticketflow.jar"]
