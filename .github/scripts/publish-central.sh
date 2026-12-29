#!/usr/bin/env bash
set -euo pipefail

api=https://central.sonatype.com/api/v1/publisher
: "${CENTRAL_USERNAME:?Missing Central username}" "${CENTRAL_PASSWORD:?Missing Central password}"
token=$(printf '%s:%s' "$CENTRAL_USERNAME" "$CENTRAL_PASSWORD" | base64 -w 0)
if [[ ${GITHUB_ACTIONS:-} == true ]]; then
    echo "::add-mask::$token"
fi
auth="Authorization: Bearer $token"
name="PureFX-${VERSION:?Missing release version}"
id=${DEPLOYMENT_ID:-}

if [[ -z "$id" ]]; then
    id=$(curl --fail-with-body --show-error --silent -H "$auth" \
        -F "bundle=@build/distributions/purefx-central-$VERSION.zip" \
        "$api/upload?publishingType=AUTOMATIC&name=$name")
fi

if [[ ! "$id" =~ ^[0-9a-fA-F-]{36}$ ]]; then
    echo "::error::Invalid Central deployment ID"
    exit 1
fi
echo "Central deployment ID: $id" | tee -a "$GITHUB_STEP_SUMMARY"

while true; do
    status=$(curl --fail-with-body --show-error --silent --retry 3 --max-time 60 \
        -X POST -H "$auth" "$api/status?id=$id")
    state=$(jq -er '.deploymentState' <<< "$status")
    echo "Central deployment $id: $state"
    case "$state" in
        PUBLISHED)
            if ! jq -e --arg name "$name" '.deploymentName == $name' <<< "$status" > /dev/null; then
                echo "::error::Central deployment does not match $name"
                exit 1
            fi
            exit 0
            ;;
        PENDING|VALIDATING|VALIDATED|PUBLISHING) sleep 20 ;;
        FAILED)
            jq '.errors' <<< "$status" >&2
            exit 1
            ;;
        *)
            echo "::error::Unexpected Central deployment state"
            exit 1
            ;;
    esac
done
