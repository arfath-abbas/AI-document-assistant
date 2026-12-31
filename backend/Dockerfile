# The backend as a container image, for linux/amd64 and linux/arm64 (the hosted server is arm64).
#
# It packages the jar that Maven already built, so the image needs no build tools and no
# emulation to make for another CPU (nothing in here is run, only copied):
#
#   cd backend && ./mvnw -B package -DskipTests
#   docker buildx build --platform linux/amd64,linux/arm64 -t docassist-backend .
#
# Needs from outside (see ../docs/DEPLOYMENT.md): Postgres with pgvector, S3-compatible
# storage, Keycloak. Settings are environment variables (the ${...} ones in application.yml).
FROM docker.io/library/eclipse-temurin:25-jre

# Folder for the embedding model (130 MB). It's downloaded on first start (checked by SHA-256),
# so keep it on a volume or every start downloads it again. Owned by the user the app runs as.
COPY --chown=10001:10001 --chmod=755 <<EOF /models/.keep
EOF
ENV DOCASSIST_MODEL_DIR=/models/bge-small-en-v1.5
VOLUME /models

COPY target/docassist-backend-*-SNAPSHOT.jar /app/app.jar

# Heap kept small: the embedding model and ONNX Runtime live outside it (measured: about
# 450 MB in total at idle with a 512 MB cap). UTC because the database driver sends the JVM's
# time zone to Postgres. Override JAVA_OPTS to change either.
ENV JAVA_OPTS="-Xmx384m -Duser.timezone=UTC --enable-native-access=ALL-UNNAMED"

USER 10001:10001
EXPOSE 8090
# No curl in this image; bash can open the connection itself
HEALTHCHECK --interval=15s --timeout=3s --start-period=60s --retries=5 \
    CMD ["bash", "-c", "exec 3<>/dev/tcp/127.0.0.1/8090 && printf 'GET /actuator/health HTTP/1.0\\r\\n\\r\\n' >&3 && grep -q '\"status\":\"UP\"' <&3"]
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
