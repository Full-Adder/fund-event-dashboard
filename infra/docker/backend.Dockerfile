# syntax=docker/dockerfile:1
# 基金事件看板后端镜像（多阶段构建）
#
# 构建上下文必须是【仓库根目录】，不是 infra/：
#   docker build -f infra/docker/backend.Dockerfile -t fund-backend:local .
#
# 运行示例（角色由 SPRING_PROFILES_ACTIVE 决定；同一镜像可部署 local/ingest/worker/query）：
#   # 本地单进程（local，需本机/容器可访问的 MySQL、Redis；Kafka 非必需）
#   docker run --rm -p 8080:8080 \
#     -e SPRING_PROFILES_ACTIVE=local \
#     -e SPRING_DATASOURCE_URL='jdbc:mysql://host.docker.internal:3306/fund_dashboard?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai&useSSL=false&allowPublicKeyRetrieval=true&rewriteBatchedStatements=true' \
#     -e SPRING_DATASOURCE_USERNAME=fund -e SPRING_DATASOURCE_PASSWORD='<从密钥注入>' \
#     -e SPRING_DATA_REDIS_HOST=host.docker.internal -e SPRING_DATA_REDIS_PORT=6379 \
#     fund-backend:local
#   # 生产角色示例（ingest 8081 / query 8082 / worker 8083；ingest/worker profile 已设 fund.transport=kafka）
#   docker run --rm -p 8081:8080 -e SPRING_PROFILES_ACTIVE=ingest -e SERVER_PORT=8080 \
#     -e FUND_KAFKA_BOOTSTRAP_SERVERS=kafka:9092 ... fund-backend:local
#   docker run --rm -p 8082:8080 -e SPRING_PROFILES_ACTIVE=query -e SERVER_PORT=8080 ... fund-backend:local
#   docker run --rm -e SPRING_PROFILES_ACTIVE=worker -e SERVER_PORT=8083 ... fund-backend:local
#
# 说明：运行阶段仅含 JRE 与 fat jar，无 curl/wget，故未内置 HEALTHCHECK；
# 由编排平台/K8s 通过 /actuator/health 做存活/就绪探针（切勿把 /actuator 暴露到公网）。

# ---------- 构建阶段 ----------
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /workspace

# 先仅拷贝 pom 并预热依赖缓存（利用 Docker 层缓存）
COPY backend/pom.xml ./pom.xml
RUN mvn -B -ntp -q dependency:go-offline

# 再拷贝源码并打包（跳过测试；测试由 CI 单独执行 scripts/verify/run-backend-tests.sh）
COPY backend/src ./src
RUN mvn -B -ntp -q -Dmaven.test.skip=true package \
    && test -f target/fund-dashboard-backend-1.0.0.jar

# ---------- 运行阶段 ----------
FROM eclipse-temurin:21-jre AS runtime
WORKDIR /app

# 以非 root 数字 UID 运行，不依赖 useradd 等工具
RUN mkdir -p /app && chown -R 10001:0 /app
COPY --from=build --chown=10001:0 /workspace/target/fund-dashboard-backend-1.0.0.jar /app/app.jar

ENV TZ=Asia/Shanghai \
    SPRING_PROFILES_ACTIVE=local \
    SERVER_PORT=8080 \
    JAVA_OPTS="-XX:MaxRAMPercentage=75 -Duser.timezone=Asia/Shanghai"

EXPOSE 8080
USER 10001

# 使用 sh -c 以支持 JAVA_OPTS 覆盖；exec 保证 java 接收信号（优雅停机）
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
