FROM --platform=$BUILDPLATFORM maven:3.9.9-eclipse-temurin-17 AS build
WORKDIR /workspace
COPY pom.xml ./
COPY gateway-core/pom.xml gateway-core/pom.xml
COPY gateway-starter/pom.xml gateway-starter/pom.xml
COPY gateway-demo/pom.xml gateway-demo/pom.xml
COPY gateway-core/src gateway-core/src
COPY gateway-starter/src gateway-starter/src
COPY gateway-demo/src gateway-demo/src
RUN mvn -B -pl gateway-demo -am package -DskipTests

FROM eclipse-temurin:17-jre
LABEL io.modelcontextprotocol.server.name="io.github.vinayduvvada/spring-mcp-gateway"
WORKDIR /app
COPY --from=build /workspace/gateway-demo/target/spring-mcp-gateway-demo-0.1.0.jar app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
