# -------------------------
# 1️⃣ Build Stage
# -------------------------
# D7 : versions figées (jamais de tag flottant) ; à mettre à jour volontairement
FROM eclipse-temurin:21.0.8_9-jdk-alpine AS build

# Définir le répertoire de travail
WORKDIR /app

# Copier le pom et télécharger les dépendances
COPY pom.xml .
COPY mvnw .
COPY .mvn .mvn
RUN chmod +x mvnw
RUN ./mvnw dependency:go-offline

# Copier le code source
COPY src ./src

# Compiler le projet et créer le JAR
RUN ./mvnw clean package -DskipTests

# -------------------------
# 2️⃣ Runtime Stage (l'image finale légère)
# -------------------------
FROM eclipse-temurin:21.0.8_9-jre-alpine

WORKDIR /app

# D2 : l'application ne tourne pas en root
RUN addgroup -S app && adduser -S -G app app

# Copier uniquement le JAR depuis l'étape build (propriété de root, lecture seule pour `app`)
COPY --from=build /app/target/kupanga-0.0.1-SNAPSHOT.jar app.jar

USER app

# D2 : l'image démarre en profil prod si l'hébergeur oublie la variable (sinon : dev, Swagger public…).
# Le compose de dev la surcharge.
ENV SPRING_PROFILES_ACTIVE=prod

# Port d'écoute (variable PORT, 8089 sur le VPS ; Render imposait 10000)
ENV PORT=8089
EXPOSE 8089

# D2 / H2 : tas fixé pour le VPS-1 (4 Go) ; la limite du conteneur (deploy/docker-compose-prod.yml) laisse de la
# place au métaspace et aux threads. Arrêt immédiat sur OutOfMemoryError : Docker redémarre le conteneur.
ENV JAVA_OPTS="-Xms256m -Xmx512m -XX:+ExitOnOutOfMemoryError"
# D2 : sonde de vivacité (état interne de l'app seulement) : une panne de Redis ou de la base ne doit pas
# faire redémarrer le conteneur en boucle (Redis est en fail-open). wget est fourni par busybox (alpine).
HEALTHCHECK --interval=30s --timeout=5s --start-period=90s --retries=3 \
    CMD wget -q -O /dev/null "http://127.0.0.1:${PORT}/actuator/health/liveness" || exit 1

# H2 : numéro de l'étiquette Git (v1.2.3) passé par la pipeline de livraison, renvoyé par GET /version.
# Déclaré en dernier : un changement de version ne refait pas les couches précédentes.
ARG APP_VERSION=dev
ENV APP_VERSION=${APP_VERSION}
LABEL org.opencontainers.image.source="https://github.com/Kupanga-App/kupanga-Api"       org.opencontainers.image.version="${APP_VERSION}"

# Commande de lancement (exec : java reçoit SIGTERM et peut s'arrêter proprement)
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
