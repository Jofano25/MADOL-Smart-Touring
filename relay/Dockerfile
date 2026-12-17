FROM eclipse-temurin:17-jdk AS build
WORKDIR /src
COPY android/app/src/main/java/com/madol/touring/Wire.java android/app/src/main/java/com/madol/touring/Hub.java relay/RelayMain.java ./
RUN javac -d /classes Wire.java Hub.java RelayMain.java
FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /classes /app/classes
USER 10001:10001
EXPOSE 47320/udp
ENTRYPOINT ["java","-XX:MaxRAMPercentage=60","-cp","/app/classes","com.madol.touring.RelayMain"]
