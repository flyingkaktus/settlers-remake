# syntax=docker/dockerfile:1

FROM eclipse-temurin:17-jdk-jammy AS build

WORKDIR /src
COPY . .

RUN ./gradlew :jsettlers.network:shadowJar --no-daemon

FROM eclipse-temurin:17-jre-jammy

WORKDIR /opt/jsettlers
COPY --from=build /src/jsettlers.network/build/libs/DedicatedJSettlersServer.jar ./DedicatedJSettlersServer.jar

EXPOSE 10214/tcp
EXPOSE 10233/udp

ENTRYPOINT ["java", "-jar", "/opt/jsettlers/DedicatedJSettlersServer.jar"]
CMD ["--no-console"]
