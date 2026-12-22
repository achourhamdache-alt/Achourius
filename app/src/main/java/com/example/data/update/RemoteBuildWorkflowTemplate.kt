package com.example.data.update

object RemoteBuildWorkflowTemplate {
  const val DEFAULT_WORKFLOW_PATH = ".github/workflows/achourius-android-build.yml"
  const val DEFAULT_WORKFLOW_FILE_NAME = "achourius-android-build.yml"
  const val DEFAULT_BUILD_BRANCH = "achourius-auto-build"
  const val ARTIFACT_NAME = "achourius-apk-update"
  const val OTA_MANIFEST_ASSET_NAME = "ota-manifest.json"
  const val OTA_MANIFEST_SIG_ASSET_NAME = "ota-manifest.json.sig"

  val workflowYaml: String =
    """
    name: Achourius Android Release & OTA Pipeline

    on:
      push:
        branches:
          - main
          - master
          - achourius-auto-build
        paths-ignore:
          - '**.md'
          - 'docs/**'
      workflow_dispatch:
        inputs:
          build_type:
            description: 'Type de build (release recommandé pour OTA)'
            required: true
            default: 'release'
            type: choice
            options:
              - release
              - debug
          release_notes:
            description: 'Notes de version optionnelles'
            required: false
            default: ''
          request_id:
            description: 'Identifiant unique du déclenchement mobile'
            required: false
            default: ''

    concurrency:
      group: achourius-android-${'$'}{{ github.ref }}
      cancel-in-progress: false

    permissions:
      contents: write

    jobs:
      verify-and-release-apk:
        runs-on: ubuntu-latest

        steps:
          - name: Checkout sources
            uses: actions/checkout@v4
            with:
              fetch-depth: 5

          - name: Set up JDK 21
            uses: actions/setup-java@v4
            with:
              distribution: 'temurin'
              java-version: '21'

          - name: Setup Gradle
            uses: gradle/actions/setup-gradle@v4

          - name: Grant gradlew execution permission
            run: chmod +x ./gradlew || true

          - name: Validate required Release secrets and derive Ed25519 public key
            id: secrets_check
            if: github.event.inputs.build_type != 'debug'
            env:
              RELEASE_KEYSTORE_BASE64: ${'$'}{{ secrets.RELEASE_KEYSTORE_BASE64 }}
              STORE_PASSWORD: ${'$'}{{ secrets.STORE_PASSWORD }}
              KEY_PASSWORD: ${'$'}{{ secrets.KEY_PASSWORD }}
              EXPECTED_RELEASE_CERT_SHA256: ${'$'}{{ secrets.EXPECTED_RELEASE_CERT_SHA256 }}
              OTA_MANIFEST_PRIVATE_KEY: ${'$'}{{ secrets.OTA_MANIFEST_PRIVATE_KEY }}
            run: |
              python3 - <<'PY'
              import base64, os, re, subprocess, sys

              required = [
                  "RELEASE_KEYSTORE_BASE64",
                  "STORE_PASSWORD",
                  "KEY_PASSWORD",
                  "EXPECTED_RELEASE_CERT_SHA256",
                  "OTA_MANIFEST_PRIVATE_KEY",
              ]
              missing = [name for name in required if not os.environ.get(name, "").strip()]
              if missing:
                  print(f"::error::Secrets Release manquants : {', '.join(missing)}", file=sys.stderr)
                  sys.exit(1)

              expected_cert = re.sub(r'[:\s]', '', os.environ["EXPECTED_RELEASE_CERT_SHA256"]).lower()
              if not re.fullmatch(r'[0-9a-f]{64}', expected_cert):
                  print("::error::EXPECTED_RELEASE_CERT_SHA256 doit contenir exactement 64 caractères hexadécimaux.", file=sys.stderr)
                  sys.exit(1)

              runner_temp = os.environ["RUNNER_TEMP"]
              raw_key_input = os.environ["OTA_MANIFEST_PRIVATE_KEY"].strip()
              priv_pem_path = os.path.join(runner_temp, "ota-ed25519-priv.pem")
              pub_pem_path = os.path.join(runner_temp, "ota-ed25519-pub.pem")
              pub_der_path = os.path.join(runner_temp, "ota-ed25519-pub.der")

              def write_pkcs8_pem_from_seed(seed_bytes):
                  if len(seed_bytes) != 32:
                      raise ValueError("La graine Ed25519 brute doit faire 32 octets.")
                  pkcs8_prefix = bytes.fromhex("302e020100300506032b657004220420")
                  der = pkcs8_prefix + seed_bytes
                  b64 = base64.b64encode(der).decode("ascii")
                  lines = [b64[i:i+64] for i in range(0, len(b64), 64)]
                  pem = "-----BEGIN PRIVATE KEY-----\n" + "\n".join(lines) + "\n-----END PRIVATE KEY-----\n"
                  with open(priv_pem_path, "w", encoding="ascii") as f:
                      f.write(pem)

              try:
                  if "BEGIN PRIVATE KEY" in raw_key_input:
                      with open(priv_pem_path, "w", encoding="ascii") as f:
                          f.write(raw_key_input + "\n")
                  else:
                      decoded = base64.b64decode(raw_key_input, validate=True)
                      if b"BEGIN PRIVATE KEY" in decoded:
                          with open(priv_pem_path, "wb") as f:
                              f.write(decoded)
                      else:
                          write_pkcs8_pem_from_seed(decoded)
                  os.chmod(priv_pem_path, 0o600)

                  subprocess.check_call(
                      ["openssl", "pkey", "-in", priv_pem_path, "-pubout", "-out", pub_pem_path],
                      stderr=subprocess.DEVNULL,
                  )
                  subprocess.check_call(
                      ["openssl", "pkey", "-in", priv_pem_path, "-pubout", "-outform", "DER", "-out", pub_der_path],
                      stderr=subprocess.DEVNULL,
                  )
                  with open(pub_der_path, "rb") as f:
                      pub_der = f.read()
                  # RFC 8410 SubjectPublicKeyInfo for Ed25519 is 44 bytes (12-byte header + 32-byte raw key)
                  if len(pub_der) != 44 or not pub_der.startswith(bytes.fromhex("302a300506032b6570032100")):
                      raise ValueError("La clé fournie dans OTA_MANIFEST_PRIVATE_KEY n'est pas une clé Ed25519 valide.")
                  raw_pub_b64 = base64.b64encode(pub_der[-32:]).decode("ascii")
              except Exception as exc:
                  print(f"::error::OTA_MANIFEST_PRIVATE_KEY invalide : {exc}", file=sys.stderr)
                  sys.exit(1)

              with open(os.environ["GITHUB_OUTPUT"], "a", encoding="utf-8") as out:
                  out.write(f"expected_cert_sha256={expected_cert}\n")
                  out.write(f"ota_public_key_b64={raw_pub_b64}\n")
              PY

          - name: Calculate monotonic versionCode, versionName and release notes
            id: version
            env:
              GH_TOKEN: ${'$'}{{ secrets.GITHUB_TOKEN }}
              CUSTOM_NOTES: ${'$'}{{ github.event.inputs.release_notes }}
            run: |
              python3 - <<'PY'
              import datetime, json, os, re, subprocess, sys, urllib.request, urllib.error

              gradle_path = "app/build.gradle.kts"
              with open(gradle_path, "r", encoding="utf-8") as f:
                  gradle_src = f.read()

              m_app_id = re.search(r'applicationId\s*=\s*"([^"]+)"', gradle_src)
              m_min = re.search(r'minSdk\s*=\s*(\d+)', gradle_src)
              m_target = re.search(r'targetSdk\s*=\s*(\d+)', gradle_src)
              m_code = re.search(r'versionCode\s*=\s*(?:[^\d\n]*\?:\s*)?(\d+)', gradle_src)
              m_name = re.search(r'versionName\s*=\s*(?:[^"\n]*\?:\s*)?"([^"]+)"', gradle_src)

              app_id = m_app_id.group(1) if m_app_id else "com.aistudio.achourius.dlkwmz"
              min_sdk = int(m_min.group(1)) if m_min else 24
              target_sdk = int(m_target.group(1)) if m_target else 36
              base_code = int(m_code.group(1)) if m_code else 1
              base_name = m_name.group(1) if m_name else "1.0.0"

              latest_code = 0
              latest_name = ""
              repo = os.environ.get("GITHUB_REPOSITORY", "")
              token = os.environ.get("GH_TOKEN", "")
              if not repo or not token:
                  print("::error::GITHUB_REPOSITORY ou GH_TOKEN manquant pour vérifier le dernier versionCode.", file=sys.stderr)
                  sys.exit(1)

              url = f"https://api.github.com/repos/{repo}/releases/latest"
              req = urllib.request.Request(
                  url,
                  headers={
                      "Authorization": f"Bearer {token}",
                      "Accept": "application/vnd.github+json",
                      "User-Agent": "achourius-ci-pipeline",
                  },
              )
              try:
                  with urllib.request.urlopen(req, timeout=15) as resp:
                      rel = json.loads(resp.read().decode("utf-8"))
                      tag = rel.get("tag_name", "")
                      m_tag = re.search(r'(?:-b|\+b)(\d+)', tag)
                      if m_tag:
                          latest_code = int(m_tag.group(1))
                      for asset in rel.get("assets", []):
                          if asset.get("name") == "ota-manifest.json":
                              mreq = urllib.request.Request(
                                  asset["url"],
                                  headers={
                                      "Authorization": f"Bearer {token}",
                                      "Accept": "application/octet-stream",
                                      "User-Agent": "achourius-ci-pipeline",
                                  },
                              )
                              with urllib.request.urlopen(mreq, timeout=15) as mresp:
                                  man = json.loads(mresp.read().decode("utf-8"))
                                  latest_code = max(latest_code, int(man.get("buildNumber") or man.get("versionCode") or 0))
                                  latest_name = str(man.get("version") or "")
                              break
              except urllib.error.HTTPError as exc:
                  if exc.code == 404:
                      # No previous published Release yet
                      latest_code = 0
                  else:
                      print(f"::error::Erreur GitHub API HTTP {exc.code} lors de la lecture de la dernière Release.", file=sys.stderr)
                      sys.exit(1)
              except Exception as exc:
                  print(f"::error::Impossible de lire le dernier versionCode publié : {exc}", file=sys.stderr)
                  sys.exit(1)

              run_num = int(os.environ.get("GITHUB_RUN_NUMBER", "1"))
              next_code = max(base_code, latest_code + 1, run_num)
              if next_code <= latest_code:
                  print(f"::error::versionCode non croissant (next={next_code} <= latest={latest_code}).", file=sys.stderr)
                  sys.exit(1)

              next_name = base_name
              if latest_name and next_name == latest_name:
                  parts = next_name.split(".")
                  if len(parts) == 3 and all(p.isdigit() for p in parts):
                      next_name = f"{parts[0]}.{parts[1]}.{max(int(parts[2]) + 1, next_code - 1)}"
                  else:
                      next_name = f"{base_name}.{next_code}"

              tag = f"v{next_name}-b{next_code}"
              apk_filename = f"achourius-downloader-{tag}.apk"
              release_date = datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")

              custom_notes = os.environ.get("CUSTOM_NOTES", "").strip()
              git_log = subprocess.check_output(
                  ["git", "log", "-n", "5", "--pretty=format:- %s (%h)"],
                  text=True,
              ).strip()
              notes = custom_notes if custom_notes else f"Mise à jour automatique #{next_code}\n{git_log}"

              with open("release-notes.md", "w", encoding="utf-8") as f:
                  f.write(notes + "\n")

              out_path = os.environ["GITHUB_OUTPUT"]
              with open(out_path, "a", encoding="utf-8") as f:
                  f.write(f"version_code={next_code}\n")
                  f.write(f"version_name={next_name}\n")
                  f.write(f"release_tag={tag}\n")
                  f.write(f"apk_filename={apk_filename}\n")
                  f.write(f"release_date={release_date}\n")
                  f.write(f"package_name={app_id}\n")
                  f.write(f"min_sdk={min_sdk}\n")
                  f.write(f"target_sdk={target_sdk}\n")
              PY

          - name: Verify unit tests and Kotlin Release compilation
            run: |
              ./gradlew :app:testDebugUnitTest --no-daemon --console=plain
              ./gradlew :app:compileReleaseKotlin \
                -PachouriusVersionCode=${'$'}{{ steps.version.outputs.version_code }} \
                -PachouriusVersionName=${'$'}{{ steps.version.outputs.version_name }} \
                -PachouriusOtaPublicKey="${'$'}{{ steps.secrets_check.outputs.ota_public_key_b64 }}" \
                -PachouriusExpectedReleaseCertSha256="${'$'}{{ steps.secrets_check.outputs.expected_cert_sha256 }}" \
                --no-daemon --console=plain

          - name: Build Signed Release APK
            if: github.event.inputs.build_type != 'debug'
            env:
              RELEASE_KEYSTORE_BASE64: ${'$'}{{ secrets.RELEASE_KEYSTORE_BASE64 }}
              STORE_PASSWORD: ${'$'}{{ secrets.STORE_PASSWORD }}
              KEY_PASSWORD: ${'$'}{{ secrets.KEY_PASSWORD }}
            run: |
              if [ -z "${'$'}RELEASE_KEYSTORE_BASE64" ] || [ -z "${'$'}STORE_PASSWORD" ] || [ -z "${'$'}KEY_PASSWORD" ]; then
                echo "::error::Secrets de signature persistante manquants (RELEASE_KEYSTORE_BASE64, STORE_PASSWORD, KEY_PASSWORD)."
                exit 1
              fi
              KEYSTORE_FILE="${'$'}{RUNNER_TEMP}/achourius-release.jks"
              printf '%s' "${'$'}RELEASE_KEYSTORE_BASE64" | base64 --decode > "${'$'}KEYSTORE_FILE"
              chmod 600 "${'$'}KEYSTORE_FILE"
              export KEYSTORE_PATH="${'$'}KEYSTORE_FILE"
              ./gradlew :app:assembleRelease \
                -PachouriusVersionCode=${'$'}{{ steps.version.outputs.version_code }} \
                -PachouriusVersionName=${'$'}{{ steps.version.outputs.version_name }} \
                -PachouriusOtaPublicKey="${'$'}{{ steps.secrets_check.outputs.ota_public_key_b64 }}" \
                -PachouriusExpectedReleaseCertSha256="${'$'}{{ steps.secrets_check.outputs.expected_cert_sha256 }}" \
                --no-daemon --console=plain

          - name: Build Debug APK (explicit workflow_dispatch debug only)
            if: github.event.inputs.build_type == 'debug'
            run: |
              ./gradlew :app:assembleDebug \
                -PachouriusVersionCode=${'$'}{{ steps.version.outputs.version_code }} \
                -PachouriusVersionName=${'$'}{{ steps.version.outputs.version_name }} \
                --no-daemon --console=plain

          - name: Verify APK signature, aapt2 metadata, generate and sign OTA manifest
            id: package
            env:
              BUILD_TYPE_INPUT: ${'$'}{{ github.event.inputs.build_type }}
              VER_CODE: ${'$'}{{ steps.version.outputs.version_code }}
              VER_NAME: ${'$'}{{ steps.version.outputs.version_name }}
              REL_TAG: ${'$'}{{ steps.version.outputs.release_tag }}
              APK_NAME: ${'$'}{{ steps.version.outputs.apk_filename }}
              REL_DATE: ${'$'}{{ steps.version.outputs.release_date }}
              PKG_NAME: ${'$'}{{ steps.version.outputs.package_name }}
              MIN_SDK: ${'$'}{{ steps.version.outputs.min_sdk }}
              TARGET_SDK: ${'$'}{{ steps.version.outputs.target_sdk }}
              EXPECTED_CERT_SHA256: ${'$'}{{ steps.secrets_check.outputs.expected_cert_sha256 }}
            run: |
              set -euo pipefail
              mkdir -p dist-apk
              if [ "${'$'}BUILD_TYPE_INPUT" = "debug" ]; then
                RAW_APK=${'$'}(find app/build/outputs/apk/debug -name '*.apk' | head -n 1)
              else
                RAW_APK=${'$'}(find app/build/outputs/apk/release -name '*.apk' | head -n 1)
              fi
              if [ -z "${'$'}RAW_APK" ] || [ ! -f "${'$'}RAW_APK" ]; then
                echo "::error::Aucun APK généré."
                exit 1
              fi

              cp "${'$'}RAW_APK" "dist-apk/${'$'}{APK_NAME}"
              cp "${'$'}RAW_APK" "dist-apk/achourius-update.apk"

              APK_SHA256=${'$'}(sha256sum "dist-apk/${'$'}{APK_NAME}" | awk '{print ${'$'}1}')
              printf '%s\n' "${'$'}APK_SHA256" > dist-apk/apk-sha256.txt
              printf '%s  %s\n' "${'$'}APK_SHA256" "${'$'}APK_NAME" > "dist-apk/${'$'}{APK_NAME}.sha256"

              SDK_ROOT="${'$'}{ANDROID_HOME:-/usr/local/lib/android/sdk}"
              APKSIGNER_BIN=${'$'}(find "${'$'}SDK_ROOT/build-tools" -name apksigner 2>/dev/null | sort -V | tail -n 1 || true)
              AAPT2_BIN=${'$'}(find "${'$'}SDK_ROOT/build-tools" -name aapt2 2>/dev/null | sort -V | tail -n 1 || true)

              if [ -z "${'$'}APKSIGNER_BIN" ] || [ ! -x "${'$'}APKSIGNER_BIN" ]; then
                echo "::error::apksigner introuvable dans Android SDK build-tools."
                exit 1
              fi
              SIGNER_OUT=${'$'}("${'$'}APKSIGNER_BIN" verify --print-certs "dist-apk/${'$'}{APK_NAME}")
              CERT_SHA256=${'$'}(printf '%s\n' "${'$'}SIGNER_OUT" | grep -m 1 'SHA-256 digest:' | awk '{print ${'$'}NF}' | tr -d ':' | tr '[:upper:]' '[:lower:]' || true)
              CERT_DN=${'$'}(printf '%s\n' "${'$'}SIGNER_OUT" | grep -m 1 'certificate DN:' || true)

              if [ "${'$'}{#CERT_SHA256}" -ne 64 ]; then
                echo "::error::Empreinte de certificat APK introuvable ou invalide."
                exit 1
              fi

              if [ "${'$'}BUILD_TYPE_INPUT" != "debug" ]; then
                if printf '%s' "${'$'}CERT_DN" | grep -qi 'CN=Android Debug'; then
                  echo "::error::APK Release refusé : signé avec un certificat Debug (CN=Android Debug)."
                  exit 1
                fi
                EXPECTED_NORM=${'$'}(printf '%s' "${'$'}EXPECTED_CERT_SHA256" | tr -d '[:space:]:' | tr '[:upper:]' '[:lower:]')
                if [ "${'$'}CERT_SHA256" != "${'$'}EXPECTED_NORM" ]; then
                  echo "::error::Certificat APK (${'$'}CERT_SHA256) différent de EXPECTED_RELEASE_CERT_SHA256."
                  exit 1
                fi
              fi

              if [ -z "${'$'}AAPT2_BIN" ] || [ ! -x "${'$'}AAPT2_BIN" ]; then
                echo "::error::aapt2 introuvable dans Android SDK build-tools."
                exit 1
              fi
              BADGING=${'$'}("${'$'}AAPT2_BIN" dump badging "dist-apk/${'$'}{APK_NAME}")
              export BADGING APK_SHA256 CERT_SHA256
              python3 - <<'PY'
              import json, os, re, sys

              badging = os.environ["BADGING"]
              pkg_m = re.search(r"package: name='([^']+)' versionCode='(\d+)' versionName='([^']+)'", badging)
              min_m = re.search(r"(?:minSdkVersion|sdkVersion):'(\d+)'", badging)
              target_m = re.search(r"targetSdkVersion:'(\d+)'", badging)
              if not pkg_m:
                  print("::error::Métadonnées package introuvables via aapt2.", file=sys.stderr)
                  sys.exit(1)

              actual_pkg, actual_code, actual_name = pkg_m.group(1), pkg_m.group(2), pkg_m.group(3)
              actual_min = min_m.group(1) if min_m else ""
              actual_target = target_m.group(1) if target_m else ""

              checks = [
                  ("packageName", actual_pkg, os.environ["PKG_NAME"]),
                  ("versionCode", actual_code, os.environ["VER_CODE"]),
                  ("versionName", actual_name, os.environ["VER_NAME"]),
                  ("minSdk", actual_min, os.environ["MIN_SDK"]),
                  ("targetSdk", actual_target, os.environ["TARGET_SDK"]),
              ]
              for field, actual, expected in checks:
                  if actual != expected:
                      print(f"::error::Incohérence aapt2 sur {field} : APK='{actual}' != attendu='{expected}'.", file=sys.stderr)
                      sys.exit(1)

              apk_name = os.environ["APK_NAME"]
              apk_path = os.path.join("dist-apk", apk_name)
              repo = os.environ["GITHUB_REPOSITORY"]
              tag = os.environ["REL_TAG"]
              with open("release-notes.md", "r", encoding="utf-8") as f:
                  notes = f.read().strip()

              manifest = {
                  "version": os.environ["VER_NAME"],
                  "buildNumber": int(os.environ["VER_CODE"]),
                  "versionCode": int(os.environ["VER_CODE"]),
                  "releaseDate": os.environ["REL_DATE"],
                  "releaseNotes": notes,
                  "downloadUrl": f"https://github.com/{repo}/releases/download/{tag}/{apk_name}",
                  "sha256": os.environ["APK_SHA256"].lower(),
                  "packageName": actual_pkg,
                  "minSdk": int(actual_min),
                  "targetSdk": int(actual_target),
                  "apkFileName": apk_name,
                  "apkSizeBytes": os.path.getsize(apk_path),
                  "tagName": tag,
                  "signingCertSha256": os.environ["CERT_SHA256"].lower(),
              }

              with open("dist-apk/ota-manifest.json", "w", encoding="utf-8") as f:
                  json.dump(manifest, f, indent=2, ensure_ascii=False)
                  f.write("\n")
              PY

              if [ "${'$'}BUILD_TYPE_INPUT" != "debug" ]; then
                PRIV_PEM="${'$'}{RUNNER_TEMP}/ota-ed25519-priv.pem"
                PUB_PEM="${'$'}{RUNNER_TEMP}/ota-ed25519-pub.pem"
                SIG_BIN="${'$'}{RUNNER_TEMP}/ota-manifest.sig.bin"
                openssl pkeyutl -sign -rawin -inkey "${'$'}PRIV_PEM" -in dist-apk/ota-manifest.json -out "${'$'}SIG_BIN"
                openssl pkeyutl -verify -pubin -rawin -inkey "${'$'}PUB_PEM" -in dist-apk/ota-manifest.json -sigfile "${'$'}SIG_BIN"
                base64 -w 0 "${'$'}SIG_BIN" > dist-apk/ota-manifest.json.sig
                echo >> dist-apk/ota-manifest.json.sig
              fi

          - name: Scrub temporary private keys immediately
            if: always()
            run: |
              for f in \
                "${'$'}{RUNNER_TEMP}/achourius-release.jks" \
                "${'$'}{RUNNER_TEMP}/ota-ed25519-priv.pem" \
                "${'$'}{RUNNER_TEMP}/ota-ed25519-pub.pem" \
                "${'$'}{RUNNER_TEMP}/ota-ed25519-pub.der" \
                "${'$'}{RUNNER_TEMP}/ota-manifest.sig.bin"; do
                if [ -f "${'$'}f" ]; then
                  shred -u "${'$'}f" 2>/dev/null || rm -f "${'$'}f"
                fi
              done

          - name: Upload workflow artifact for mobile phone build client
            uses: actions/upload-artifact@v4
            with:
              name: achourius-apk-update
              path: |
                dist-apk/achourius-update.apk
                dist-apk/apk-sha256.txt
                dist-apk/ota-manifest.json
                dist-apk/ota-manifest.json.sig
              retention-days: 5
              if-no-files-found: warn

          - name: Publish GitHub Release with signed APK, OTA manifest and Ed25519 signature
            if: github.event.inputs.build_type != 'debug'
            env:
              GH_TOKEN: ${'$'}{{ secrets.GITHUB_TOKEN }}
            run: |
              set -euo pipefail
              TAG="${'$'}{{ steps.version.outputs.release_tag }}"
              APK_NAME="${'$'}{{ steps.version.outputs.apk_filename }}"
              for required_file in \
                "dist-apk/${'$'}{APK_NAME}" \
                "dist-apk/ota-manifest.json" \
                "dist-apk/ota-manifest.json.sig" \
                "dist-apk/${'$'}{APK_NAME}.sha256"; do
                if [ ! -s "${'$'}required_file" ]; then
                  echo "::error::Fichier de Release manquant ou vide : ${'$'}required_file"
                  exit 1
                fi
              done
              gh release create "${'$'}TAG" \
                "dist-apk/${'$'}{APK_NAME}" \
                "dist-apk/ota-manifest.json" \
                "dist-apk/ota-manifest.json.sig" \
                "dist-apk/${'$'}{APK_NAME}.sha256" \
                --title "Achourius Downloader ${'$'}{{ steps.version.outputs.version_name }} (build ${'$'}{{ steps.version.outputs.version_code }})" \
                --notes-file release-notes.md \
                --latest
    """.trimIndent() + "\n"
}
