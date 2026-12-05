# Dev builds only. Release signing and publishing live in .github/workflows/release.yml.
# The dev APK has applicationId com.dlawregiets.baassh.dev and label "BaaSSH dev",
# so it installs next to a release build.

GRADLE := ./gradlew
VERSION_FILE := gradle.properties
APK    := app/build/outputs/apk/debug/app-debug.apk
SO     := app/src/main/jniLibs/arm64-v8a/libbaassh-core.so

.PHONY: dev install-dev test native clean bump-major bump-minor bump-patch tag tag-dry

dev: $(SO)
	$(GRADLE) :app:assembleDebug

# A dev APK without libbaassh-core.so installs and then fails at the first SSH
# call, so build it instead of shipping a broken one.
$(SO):
	@echo "$(SO) is missing; run 'make native' (needs the toolchains from scripts/build-toolchains.sh)" >&2
	@exit 1

native:
	./scripts/build-native.sh arm64-v8a

install-dev: dev
	adb install -r $(APK)

test:
	$(GRADLE) test

clean:
	$(GRADLE) clean

# The version lives in one place; app/build.gradle.kts derives versionCode from it.
# Bumping minor resets patch to 0, bumping major resets minor and patch to 0.
define bump_version
	@awk -v part=$(1) 'BEGIN { FS = "[.=]" } \
	  $$1 == "appVersion" { \
	    if (part == "major") { $$2++; $$3 = 0; $$4 = 0 } \
	    else if (part == "minor") { $$3++; $$4 = 0 } \
	    else { $$4++ } \
	    print "appVersion=" $$2 "." $$3 "." $$4; next \
	  } \
	  { print }' $(VERSION_FILE) > $(VERSION_FILE).tmp
	@mv $(VERSION_FILE).tmp $(VERSION_FILE)
	@grep '^appVersion=' $(VERSION_FILE)
endef

bump-major:
	$(call bump_version,major)

bump-minor:
	$(call bump_version,minor)

bump-patch:
	$(call bump_version,patch)

# Derives the bump from Conventional Commits since the last tag, then commits and tags.
tag:
	./scripts/tag-release.sh

tag-dry:
	DRY_RUN=1 ./scripts/tag-release.sh
