# ---- build stage ----
FROM maven:3.9.9-eclipse-temurin-17 AS build
WORKDIR /build
COPY pom.xml .
COPY src ./src
RUN mvn -B -q -Dmaven.test.skip=true package

# ---- runtime stage ----
FROM eclipse-temurin:17.0.12_7-jre-jammy
RUN useradd --system --create-home appuser
WORKDIR /app
COPY --from=build /build/target/bond-pricer-1.0.0.jar app.jar
COPY sample-data ./sample-data
USER appuser
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
# default: run the end-to-end evaluation on sample data (override with "server" to start the REST API)
CMD ["evaluate", "/app/sample-data/sample-bonds.json", "100000"]