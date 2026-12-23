# Builds the relay from this folder. The result holds one static program and nothing else.
FROM golang:1.27-alpine AS build
WORKDIR /src
COPY server/go.mod server/go.sum ./
RUN go mod download
COPY server/ ./
COPY brand.properties /brand.properties
RUN \
    name=$(sed -n 's/^name=//p' /brand.properties); scheme=$(sed -n 's/^scheme=//p' /brand.properties); version=$(sed -n 's/^version=//p' /brand.properties); \
    CGO_ENABLED=0 go build -trimpath -ldflags "-s -w -X 'main.version=$version' -X 'main.product=$name' -X 'relay/internal/api.Scheme=$scheme'" -o /relay .
RUN mkdir /data

FROM scratch
COPY --from=build /etc/ssl/certs/ca-certificates.crt /etc/ssl/certs/
COPY --from=build /relay /relay
COPY --from=build --chown=65532:65532 /data /data
USER 65532
ENV RELAY_DATA=/data
VOLUME /data
EXPOSE 8443/tcp 3478/udp 3478/tcp
ENTRYPOINT ["/relay"]
