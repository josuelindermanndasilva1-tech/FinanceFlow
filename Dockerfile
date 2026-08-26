# ---------- build ----------
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build

# O pom vem antes do src: a camada de dependencias so e invalidada quando o
# pom muda, nao a cada alteracao de codigo.
COPY pom.xml .
RUN mvn -B dependency:go-offline

COPY src ./src
# Os *IT sobem Postgres via Testcontainers e exigiriam Docker dentro do build.
# A suite roda na maquina (./mvnw test) e no CI, nao aqui.
RUN mvn -B clean package -DskipTests

# ---------- runtime ----------
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app

RUN addgroup -S spring && adduser -S spring -G spring
USER spring

# O jar fica com dono root e o processo roda como spring: a aplicacao nao
# consegue reescrever o proprio binario.
COPY --from=build /build/target/*.jar app.jar

EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
