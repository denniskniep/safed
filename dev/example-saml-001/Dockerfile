
# Empty fallback. Replaced by the named build context "maven-repo" (a local Maven repository), if one is passed.
FROM scratch AS maven-repo

#--------------Build-Container------------------
FROM maven:3.9-eclipse-temurin-21 AS build

WORKDIR /app/

COPY --from=maven-repo / /root/.m2/repository/
# These files record the origin of each artifact in a format that differs between Maven versions.
# Without them, Maven uses the copied artifacts instead of downloading them again.
RUN find /root/.m2/repository -name _remote.repositories -delete

COPY ./ /app/

RUN mvn clean install
#--------------Execution-Container---------------
FROM eclipse-temurin:21-jdk-noble

WORKDIR /app

COPY --from=build /app/target/example-*.jar /app/example.jar

# EnableDynamicAgentLoading is necessary for mockito
CMD ["java", "-Duser.timezone=UTC", "-XX:+EnableDynamicAgentLoading", "-jar", "/app/example.jar"]
