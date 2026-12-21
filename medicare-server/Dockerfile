# syntax=docker/dockerfile:1
# MediCare 后端镜像：多阶段构建，运行期非 root。构建走项目内的阿里云 Maven 镜像
#（.mvn/settings.xml），单次 mvn 完成依赖解析与打包。

# ---------- 构建阶段 ----------
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /workspace

# .mvn/maven.config 会让 mvn 自动读取 .mvn/settings.xml（阿里云镜像）
COPY .mvn ./.mvn
COPY pom.xml .
COPY src ./src
RUN mvn -B -q -DskipTests package && cp target/*.jar /workspace/app.jar

# ---------- 运行阶段 ----------
FROM eclipse-temurin:21-jre-alpine AS runtime

# alpine 自带 busybox wget，healthcheck 不需要额外装包
RUN addgroup -S -g 10001 app && adduser -S -u 10001 -G app app
WORKDIR /app
COPY --from=build /workspace/app.jar app.jar

# 应用按 user.dir 推断"项目根"。镜像里 user.dir=/app，需要有 medicare-server 子目录
# 才会把根判定为 /app（否则退化成 /，上传目录跑到 /system-uploads）。
# 自指软链让 resolveProjectRoot() 得到 /app，并把可写目录预先建成 10001 所有，
# 这样挂载空命名卷时 Docker 会继承属主，非 root 也能写入。
RUN ln -sfn /app /app/medicare-server \
    && mkdir -p /app/systemRAGFiles /app/system-uploads /app/data \
    && chown -R 10001:10001 /app

USER 10001
ENV TZ=Asia/Shanghai \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=70 -XX:+UseG1GC" \
    SPRING_PROFILES_ACTIVE=prod

EXPOSE 8080

# 只探活；application.yml 里仅开放 /actuator/health
HEALTHCHECK --interval=15s --timeout=3s --start-period=60s --retries=5 \
  CMD wget -qO- http://127.0.0.1:8080/actuator/health | grep -q '"status":"UP"'

ENTRYPOINT ["java", "-jar", "/app/app.jar"]

# ---------- 开发阶段（源码挂载，容器内 mvn spring-boot:run） ----------
FROM build AS dev
WORKDIR /workspace
RUN apt-get update && apt-get install -y --no-install-recommends curl && rm -rf /var/lib/apt/lists/*
CMD ["mvn", "-q", "spring-boot:run"]
