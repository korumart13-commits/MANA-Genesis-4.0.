# One user-facing MANA application. Settings and Control Center are screens inside
# the same Gradle-built ManaLauncher APK; do not install duplicate standalone apps.
# ManaBrainService is an internal platform Binder bridge, not a second user-facing app.
PRODUCT_PACKAGES += \
    ManaLauncher \
    ManaBrainService
