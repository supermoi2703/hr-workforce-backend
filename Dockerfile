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
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+UseSerialGC"
ENTRYPOINT ["java", "-jar", "app.jar"]
