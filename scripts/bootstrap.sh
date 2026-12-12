#!/bin/sh
set -eu

AUTHOR_URL="${AUTHOR_URL:-http://localhost:8080}"
PUBLISH_URL="${PUBLISH_URL:-http://localhost:8081}"
SLING_USER="${SLING_USER:-admin}"
SLING_PASS="${SLING_PASS:-admin}"
HTL_DIR="${HTL_DIR:-./sling-htl}"
BUNDLE_JAR="${BUNDLE_JAR:-./scada-osgi-bundle/target/scada-osgi-bundle-1.0.0.jar}"

wait_for_sling() {
  name="$1"
  url="$2"
  echo "[bootstrap] Waiting for ${name} at ${url}..."
  attempt=0
  max_attempts=60
  while [ "$attempt" -lt "$max_attempts" ]; do
    bundles_code=$(curl -s -o /dev/null -w "%{http_code}" -u "${SLING_USER}:${SLING_PASS}" "${url}/system/console/bundles.json" || true)
    content_code=$(curl -s -o /dev/null -w "%{http_code}" -u "${SLING_USER}:${SLING_PASS}" "${url}/content.json" || true)
    if [ "$bundles_code" = "200" ] && [ "$content_code" = "200" ]; then
      echo "[bootstrap] ${name} is ready (bundles=200, jcr/content=200)."
      return 0
    fi
    attempt=$((attempt + 1))
    sleep 2
  done
  echo "[bootstrap] ERROR: ${name} did not become ready at ${url} within $((max_attempts * 2))s." >&2
  return 1
}

provision_instance() {
  name="$1"
  url="$2"
  echo "[bootstrap] Provisioning ${name} (${url})..."

  # Create component folders
  curl -fsS -u "${SLING_USER}:${SLING_PASS}" -F "jcr:primaryType=sling:Folder" "${url}/apps/scada" > /dev/null
  curl -fsS -u "${SLING_USER}:${SLING_PASS}" -F "jcr:primaryType=sling:Folder" "${url}/apps/scada/components" > /dev/null
  curl -fsS -u "${SLING_USER}:${SLING_PASS}" -F "jcr:primaryType=sling:Folder" "${url}/apps/scada/components/incident" > /dev/null
  curl -fsS -u "${SLING_USER}:${SLING_PASS}" -F "jcr:primaryType=sling:Folder" "${url}/apps/scada/components/dashboard" > /dev/null

  # Upload HTL templates
  curl -fsS -u "${SLING_USER}:${SLING_PASS}" -T "${HTL_DIR}/incident.html" "${url}/apps/scada/components/incident/incident.html" > /dev/null
  curl -fsS -u "${SLING_USER}:${SLING_PASS}" -T "${HTL_DIR}/dashboard.html" "${url}/apps/scada/components/dashboard/dashboard.html" > /dev/null

  # Create content tree & bind dashboard resourceType
  curl -fsS -u "${SLING_USER}:${SLING_PASS}" -F "jcr:primaryType=sling:Folder" "${url}/content/scada" > /dev/null
  curl -fsS -u "${SLING_USER}:${SLING_PASS}" \
    -F "jcr:primaryType=sling:OrderedFolder" \
    -F "sling:resourceType=scada/components/dashboard" \
    "${url}/content/scada/incidents" > /dev/null

  # Create AEM-style DAM folder tree (/content/dam/scada)
  curl -fsS -u "${SLING_USER}:${SLING_PASS}" -F "jcr:primaryType=sling:Folder" "${url}/content/dam" > /dev/null
  curl -fsS -u "${SLING_USER}:${SLING_PASS}" -F "jcr:primaryType=sling:Folder" "${url}/content/dam/scada" > /dev/null

  # Provision genuine JCR System User (rep:SystemUser), ACLs & OSGi ServiceUserMapper
  # mapping for ScadaWorkflowAuditListener via Sling ServiceUser WebConsole
  curl -s -o /dev/null -u "${SLING_USER}:${SLING_PASS}" \
    -F "name=scada-workflow-user" \
    -F "userPath=system/scada" \
    -F "bundle=com.scada.scada-osgi-bundle" \
    -F "subService=scada-workflow-service" \
    -F "appPath=/apps/scada" \
    -F "acl-path-0=/content/scada" \
    -F "acl-privilege-0=jcr:all" \
    -F "acl-path-1=/content/dam/scada" \
    -F "acl-privilege-1=jcr:all" \
    "${url}/system/console/serviceusers"

  # Wait briefly for JcrInstaller to pick up /apps/scada/config OSGi service user mapping
  sleep 2

  # Install & start OSGi bundle if built JAR is present
  if [ -f "${BUNDLE_JAR}" ]; then
    echo "[bootstrap] Installing OSGi bundle ${BUNDLE_JAR} to ${name}..."
    curl -fsS -u "${SLING_USER}:${SLING_PASS}" \
      -F action=install \
      -F bundlestartlevel=20 \
      -F bundlestart=start \
      -F "bundlefile=@${BUNDLE_JAR}" \
      "${url}/system/console/bundles" > /dev/null

    # Wait until bundle reaches Active state
    b_attempt=0
    b_state="unknown"
    while [ "$b_attempt" -lt 20 ]; do
      state_json=$(curl -fsS -u "${SLING_USER}:${SLING_PASS}" "${url}/system/console/bundles/com.scada.scada-osgi-bundle.json" || true)
      b_state=$(printf '%s' "$state_json" | grep -o '"state":"[^"]*"' | head -n 1 || echo 'unknown')
      if [ "$b_state" = '"state":"Active"' ]; then
        break
      fi
      b_attempt=$((b_attempt + 1))
      sleep 2
    done
    echo "[bootstrap] ${name} OSGi bundle status: ${b_state}"
  else
    echo "[bootstrap] WARNING: OSGi bundle JAR not found at ${BUNDLE_JAR}. Run 'mvn -B -f scada-osgi-bundle/pom.xml clean package' and re-run bootstrap." >&2
  fi
}

wait_for_sling "sling-author" "${AUTHOR_URL}"
wait_for_sling "sling-publish" "${PUBLISH_URL}"

provision_instance "sling-author" "${AUTHOR_URL}"
provision_instance "sling-publish" "${PUBLISH_URL}"

echo "[bootstrap] Multi-tier AEM SCADA stack provisioning complete."
