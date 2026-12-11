# Stage 1: Build Vue 3 + Element Plus frontend
FROM node:22-alpine AS frontend-builder
WORKDIR /frontend
COPY frontend/package*.json ./
RUN npm ci
COPY frontend ./
RUN npm run build

# Stage 2: Build Spring Boot jar with compiled frontend in static/
FROM maven:3.9-eclipse-temurin-21-alpine AS backend-builder
WORKDIR /build
COPY pom.xml .
RUN mvn dependency:go-offline -B
COPY src ./src
RUN rm -rf src/main/resources/static/*
COPY --from=frontend-builder /frontend/dist ./src/main/resources/static
RUN mvn package -DskipTests -B

# Stage 3: Lightweight JRE runtime
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
ENV TZ=Asia/Shanghai
COPY --from=backend-builder /build/target/flash-trade-0.1.0.jar app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-XX:+UseContainerSupport", "-Xms128m", "-Xmx288m", "-XX:MaxMetaspaceSize=96m", "-jar", "app.jar"]
