# Build: JDK + Maven wrapper. Test đã chạy ở CI nên bỏ qua ở đây.
FROM eclipse-temurin:21-jdk AS build
WORKDIR /app
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN chmod +x mvnw && ./mvnw -B -ntp dependency:go-offline
COPY src/ src/
# Hỏi đáp chính sách đọc tài liệu từ classpath policies/ (pom.xml lấy từ docs/policies). Thiếu thì trợ lý ở NOT_READY.
COPY docs/policies/ docs/policies/
RUN ./mvnw -B -ntp package -Dmaven.test.skip=true \
 && jar tf target/backend-*.jar | grep -q "BOOT-INF/classes/policies/leave.md"

# Runtime: chỉ JRE, user không phải root
FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S app && adduser -S app -G app
WORKDIR /app
COPY --from=build /app/target/backend-*.jar app.jar
USER app
EXPOSE 8080
# Render free 512 MB: heap 50% (256 MB), metaspace + code cache + stack + direct memory đều có trần
# để tổng RSS không chạm 512 MB. C1-only (TieredStopAtLevel=1) bớt RAM và CPU biên dịch trên 0,1 CPU.
# Hết heap thì thoát hẳn để Render khởi động lại, không treo nửa sống nửa chết.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=50 -XX:MaxMetaspaceSize=220m -XX:ReservedCodeCacheSize=64m  -XX:MaxDirectMemorySize=64m -Djdk.nio.maxCachedBufferSize=262144 -Xss512k -XX:TieredStopAtLevel=1  -XX:+UseSerialGC -XX:+ExitOnOutOfMemoryError -Djdk.tls.client.protocols=TLSv1.2"
ENTRYPOINT ["java", "-jar", "app.jar"]
