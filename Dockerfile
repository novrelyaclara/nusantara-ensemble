FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
# Libraries change rarely, so they get their own cached layer.
RUN mvn -q -B dependency:go-offline
COPY src src
RUN mvn -q -B -DskipTests package && java -Djarmode=tools -jar target/ensemble.jar extract --destination ready

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /app/ready .
# Starts once now and remembers the loaded classes, so later starts are much quicker on small machines.
RUN java -XX:ArchiveClassesAtExit=ensemble.jsa -Dspring.context.exit=onRefresh -Dspring.profiles.active=standalone -jar ensemble.jar > /dev/null && test -s ensemble.jsa
USER 10001
EXPOSE 8080 8081
ENTRYPOINT ["java", "-XX:SharedArchiveFile=ensemble.jsa", "-XX:MaxRAMPercentage=50", "-jar", "ensemble.jar"]
