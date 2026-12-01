# MANA Ω — формат модульного обновления

Цель: один архив, устроенный как пакет игры для ПК — с отдельными каталогами ресурсов, модулей, конфигурации, движка и обновлений.

## Структура
MANA-Ω/
- MANA_OMEGA_ENTRY.json
- app/ — APK и метаданные совместимости
- avatar/ — character anchor, PNG reference, GLB/glTF, animation
- design/ — tokens, components, screens, wallpapers
- lockscreen/ — wallpapers и lockscreen resources
- modules/ — модули и их manifest/status
- engine/ — локальный runtime, адаптеры, лицензии
- models/Gemma/ — модель отдельно от APK, лицензия и SHA-256
- memory/ — только schema и миграции, не пользовательские данные
- voice/ — офлайн-голосовые модели и manifest
- game/ — игровые интеграции и companion packs
- firmware/ — только AOSP source/metadata; не смешивать с APK
- config/ — package.json, modules.json, permissions.json
- updates/ — подписанные manifests, changelog, rollback metadata
- logs/ — диагностические схемы; личные логи не включать

## Entry manifest
schemaVersion, packageId, releaseVersion, minAndroid, maxTestedAndroid, targetDevices. Каждый компонент: id, version, path, sha256, size, required, dependencies, installMode. Подпись — detached signature over canonical manifest.

Install order: compatibility → signature/hash → backup → staged extraction → module migration → health check → commit; иначе rollback.

Preserve unknown optional modules during update. Never delete existing modules because they are not recognized. Never bundle API keys, personal memory, call logs, contacts or private files. Gemma weights are large and remain separate from APK; full archive may carry model artifact with explicit license acknowledgement and hash verification. Firmware is a separate release channel and cannot be installed by ordinary APK installer.

## Required validation
No duplicate package id; version monotonicity; no path traversal; no symlinks escaping root; size bounds; hash/signature match; dependency graph acyclic; unknown module preservation; interrupted update recovery.