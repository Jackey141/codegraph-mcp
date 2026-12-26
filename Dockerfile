# ---------- Stage 1: Maven build + pre-index SQLite graph snapshot ----------
FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /build

# Copy POM first to leverage Docker layer caching for dependencies
COPY JAVA-MCP/pom.xml ./JAVA-MCP/pom.xml
WORKDIR /build/JAVA-MCP
RUN mvn -B -q dependency:go-offline || true

COPY JAVA-MCP/src ./src
# Put sample repo at the SAME absolute path (/opt/shop) used at runtime so repo_root & source snippets resolve
COPY JAVA-MCP/fixtures/shop /opt/shop
RUN mvn -B -q package -DskipTests \
    && java -XX:MaxRAMPercentage=60.0 -jar target/codegraph-mcp.jar index /opt/shop --db /build/data/shop.db --full --resolver auto

# ---------- Stage 2: lightweight JRE runtime ----------
FROM eclipse-temurin:21-jre-jammy
WORKDIR /app

COPY --from=build /build/JAVA-MCP/target/codegraph-mcp.jar /app/codegraph-mcp.jar
COPY --from=build /build/data/shop.db /app/data/shop.db
COPY --from=build /opt/shop /opt/shop
COPY web/ /app/web/

# Hugging Face Spaces uses 7860 by default; Render injects its own PORT env at runtime.
ENV PORT=7860 \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=60.0 -XX:+UseSerialGC"
EXPOSE 7860

# Single service serves frontend (/), REST API (/api/*) and bundled SQLite graph data.
ENTRYPOINT ["java", "-jar", "/app/codegraph-mcp.jar", "serve", "--db", "/app/data/shop.db", "--web", "/app/web", "--host", "0.0.0.0"]
