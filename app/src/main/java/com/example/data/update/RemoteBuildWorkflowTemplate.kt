package com.example.data.update

object RemoteBuildWorkflowTemplate {
  const val DEFAULT_WORKFLOW_PATH = ".github/workflows/achourius-android-build.yml"
  const val DEFAULT_WORKFLOW_FILE_NAME = "achourius-android-build.yml"
  const val DEFAULT_BUILD_BRANCH = "achourius-auto-build"
  const val ARTIFACT_NAME = "achourius-apk-update"
  const val OTA_MANIFEST_ASSET_NAME = "ota-manifest.json"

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

          - name: Set up JDK 17
            uses: actions/setup-java@v4
            with:
              distribution: 'temurin'
              java-version: '17'

          - name: Setup Gradle
            uses: gradle/actions/setup-gradle@v4

          - name: Grant gradlew execution permission
            run: chmod +x ./gradlew || true

          - name: Calculate monotonic versionCode, versionName and release notes
            id: version
            env:
              GH_TOKEN: ${'$'}{{ secrets.GITHUB_TOKEN }}
              CUSTOM_NOTES: ${'$'}{{ github.event.inputs.release_notes }}
            run: |
              python3 - <<'PY'
              import datetime, json, os, re, subprocess, urllib.request, urllib.error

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
              if repo and token:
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
                  except urllib.error.HTTPError:
                      pass
                  except Exception:
                      pass

              run_num = int(os.environ.get("GITHUB_RUN_NUMBER", "1"))
              next_code = max(base_code, latest_code + 1, run_num)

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
              ./gradlew :app:testDebugUnitTest :app:compileReleaseKotlin \
                -PachouriusVersionCode=${'$'}{{ steps.version.outputs.version_code }} \
                -PachouriusVersionName=${'$'}{{ steps.version.outputs.version_name }} \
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
                --no-daemon --console=plain

          - name: Build Debug APK (explicit workflow_dispatch debug only)
            if: github.event.inputs.build_type == 'debug'
            run: |
              ./gradlew :app:assembleDebug \
                -PachouriusVersionCode=${'$'}{{ steps.version.outputs.version_code }} \
                -PachouriusVersionName=${'$'}{{ steps.version.outputs.version_name }} \
                --no-daemon --console=plain

          - name: Scrub temporary keystore immediately
            if: always()
            run: |
              KEYSTORE_FILE="${'$'}{RUNNER_TEMP}/achourius-release.jks"
              if [ -f "${'$'}KEYSTORE_FILE" ]; then
                shred -u "${'$'}KEYSTORE_FILE" 2>/dev/null || rm -f "${'$'}KEYSTORE_FILE"
              fi

          - name: Verify APK, compute SHA-256 and generate OTA JSON manifest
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
            run: |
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

              CERT_SHA256=""
              APKSIGNER_BIN=${'$'}(find "${'$'}{ANDROID_HOME:-/usr/local/lib/android/sdk}/build-tools" -name apksigner 2>/dev/null | sort -V | tail -n 1 || true)
              if [ -n "${'$'}APKSIGNER_BIN" ] && [ -x "${'$'}APKSIGNER_BIN" ]; then
                SIGNER_OUT=${'$'}("${'$'}APKSIGNER_BIN" verify --print-certs "dist-apk/${'$'}{APK_NAME}")
                CERT_SHA256=${'$'}(printf '%s\n' "${'$'}SIGNER_OUT" | grep -m 1 'SHA-256 digest:' | awk '{print ${'$'}NF}' | tr '[:upper:]' '[:lower:]' || true)
              fi

              export APK_SHA256
              export CERT_SHA256
              python3 - <<'PY'
              import json, os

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
                  "packageName": os.environ["PKG_NAME"],
                  "minSdk": int(os.environ["MIN_SDK"]),
                  "targetSdk": int(os.environ["TARGET_SDK"]),
                  "apkFileName": apk_name,
                  "apkSizeBytes": os.path.getsize(apk_path),
                  "tagName": tag,
              }
              cert_sha = os.environ.get("CERT_SHA256", "").strip().lower()
              if len(cert_sha) == 64:
                  manifest["signingCertSha256"] = cert_sha

              with open("dist-apk/ota-manifest.json", "w", encoding="utf-8") as f:
                  json.dump(manifest, f, indent=2, ensure_ascii=False)
                  f.write("\n")
              PY

          - name: Upload workflow artifact for mobile phone build client
            uses: actions/upload-artifact@v4
            with:
              name: achourius-apk-update
              path: |
                dist-apk/achourius-update.apk
                dist-apk/apk-sha256.txt
                dist-apk/ota-manifest.json
              retention-days: 5

          - name: Publish GitHub Release with signed APK and OTA JSON manifest
            if: github.event.inputs.build_type != 'debug'
            env:
              GH_TOKEN: ${'$'}{{ secrets.GITHUB_TOKEN }}
            run: |
              TAG="${'$'}{{ steps.version.outputs.release_tag }}"
              APK_NAME="${'$'}{{ steps.version.outputs.apk_filename }}"
              gh release create "${'$'}TAG" \
                "dist-apk/${'$'}{APK_NAME}" \
                "dist-apk/ota-manifest.json" \
                "dist-apk/${'$'}{APK_NAME}.sha256" \
                --title "Achourius Downloader ${'$'}{{ steps.version.outputs.version_name }} (build ${'$'}{{ steps.version.outputs.version_code }})" \
                --notes-file release-notes.md \
                --latest
    """.trimIndent() + "\n"
}
