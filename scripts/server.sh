#!/bin/sh
# Builds the server.   sh scripts/server.sh          for this computer, into dist/
#                      sh scripts/server.sh all      for every supported system
#                      sh scripts/server.sh test     for the app's tests, into server/build/
set -eu
cd "$(dirname "$0")/.."
get() { sed -n "s/^$1=//p" brand.properties | tr -d '\r'; }
flags="-s -w -X 'main.version=$(get version)' -X 'main.product=$(get name)' -X 'relay/internal/api.Scheme=$(get scheme)'"
build() { # system processor file
    echo "$3"
    (cd server && CGO_ENABLED=0 GOOS=$1 GOARCH=$2 GOARM=7 go build -trimpath -ldflags "$flags" -o "../$3" .)
}
ext() { [ "$1" = windows ] && echo .exe || true; }
mkdir -p dist
case "${1:-}" in
    all) for t in linux/amd64 linux/arm64 linux/arm windows/amd64 darwin/arm64; do o=${t%/*}; a=${t#*/}; build "$o" "$a" "dist/relay-$o-$a$(ext "$o")"; done ;;
    test) flags="-X 'relay/internal/api.Scheme=relayapp'"; build "$(go env GOOS)" "$(go env GOARCH)" "server/build/relay-test$(ext "$(go env GOOS)")" ;;
    *) o=$(go env GOOS); a=$(go env GOARCH); build "$o" "$a" "dist/relay-$o-$a$(ext "$o")" ;;
esac
