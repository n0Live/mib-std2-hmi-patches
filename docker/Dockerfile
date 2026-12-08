# Based on the HMI Parameters build image. J9 on the head unit requires major version 47.
FROM eclipse-temurin:8u512-b09-jdk-noble

RUN apt-get update && apt-get install -y --no-install-recommends \
    python3 python3-bitstring clang-18=1:18.1.3-1ubuntu1 lld-18=1:18.1.3-1ubuntu1 \
    && rm -rf /var/lib/apt/lists/*

WORKDIR /work
ENTRYPOINT ["python3", "/work/build.py"]
