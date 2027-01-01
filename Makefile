# The quality gate for the agent factory (i247.yaml) and .github/workflows/check.yml.

# Worktrees have no local.properties, so fall back to Android Studio's default SDK path.
export ANDROID_HOME ?= $(HOME)/Android/Sdk

.PHONY: check
check:
	./gradlew testDebugUnitTest lintDebug
