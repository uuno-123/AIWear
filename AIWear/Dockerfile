# ============================================================
# AIWear Java 后端镜像（多阶段构建）
# 阶段1: Maven + Java 17 编译打包
# 阶段2: Java 17 JRE 运行 fat jar
# 注意: 不写入任何密钥；密钥全部由容器运行时环境变量注入
# ============================================================
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /build
# 先只复制 pom.xml，利用 Docker 层缓存加速依赖下载
COPY pom.xml .
RUN mvn -q dependency:go-offline -DskipTests
# 再复制源码并打包（跳过测试，测试在 CI/本地单独执行）
COPY src ./src
RUN mvn -q clean package -DskipTests

# ---------- 运行阶段 ----------
FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /build/target/AIWear-1.0-SNAPSHOT.jar /app/app.jar
# 预创建存储目录，便于运行时挂载 Volume（不放入任何图片数据）
RUN mkdir -p /app/local-oss /app/uploads
EXPOSE 8081
# JVM 内存可按服务器规格通过 JAVA_TOOL_OPTIONS 覆盖
ENTRYPOINT ["java", "-Xms512m", "-Xmx1g", "-jar", "/app/app.jar"]
