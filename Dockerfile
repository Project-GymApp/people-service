FROM eclipse-temurin:26-jdk-alpine AS build
WORKDIR /app
COPY .mvn .mvn
COPY mvnw pom.xml ./
COPY src/main src/main
RUN --mount=type=cache,target=/root/.m2 sh mvnw -q -B -Dmaven.test.skip=true package && mv target/*.jar app.jar

FROM eclipse-temurin:26-jre-alpine
WORKDIR /app
RUN adduser -D -u 1000 app
COPY --from=build /app/app.jar ./
USER app
EXPOSE 8082 8182 9082
CMD ["java", "-jar", "app.jar"]
