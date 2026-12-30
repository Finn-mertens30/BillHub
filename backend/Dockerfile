# syntax=docker/dockerfile:1

# ---------- 构建阶段：Maven 打包可执行 jar（依赖缓存在 BuildKit cache 中，改代码不必重下依赖） ----------
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /build
COPY pom.xml .
COPY src ./src
RUN --mount=type=cache,target=/root/.m2 mvn -B -ntp -DskipTests package

# ---------- 运行阶段：JRE + curl（供 compose 健康检查调用 /api/health） ----------
FROM eclipse-temurin:17-jre-alpine
WORKDIR /app
RUN apk add --no-cache curl
COPY --from=build /build/target/billhub-backend-*.jar /app/app.jar
ENV TZ=Asia/Shanghai \
    JAVA_OPTS="-XX:MaxRAMPercentage=75 -Duser.timezone=Asia/Shanghai"
EXPOSE 8080
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
