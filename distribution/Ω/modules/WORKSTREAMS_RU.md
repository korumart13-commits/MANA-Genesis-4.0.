# MANA XZ — параллельные инженерные направления

Это разделение задач и контрактов модулей, а не утверждение о запуске отдельных автономных ИИ-агентов. Все направления интегрируются в один продукт и один MANA Brain.

## A. Visual Shell
Главный экран, нижняя навигация, app drawer, Recents handoff, iOS 13-style Control Center/Lock Screen visuals, Samsung One UI-style app drawer and recents, widgets, themes, wallpaper studio, icon system. Результат: Android components, preview screenshots, accessibility tests.

## B. Avatar Production
Character anchor, turnaround PNGs, expression sheet, materials, rigging. Существующий GLTF не заменять до проверки. Результат: reference pack, GLB/glTF, rig/animation acceptance report.

## C. MANA Brain & Engine
Single process owner, local Gemma/LiteRT-LM, cloud providers, tool permissions. OpenAI bridge: owner-provided key, encrypted storage, bounded registered tools. Результат: JVM/Android tests, model-load and offline inference evidence.

## D. Modules & Integrations
Memory, Diary, Life Manager, Smart Receptionist, Contact Intelligence, Voice, Yandex/VK, devices, Game Intelligence, Minecraft. Каждый модуль использует общий контракт статуса, разрешений, ошибок и обновлений. Функции не удаляются; недоступные состояния обозначаются явно.

## E. Recovery, Update & Security
Signed package manifest, SHA-256, staged update, rollback, backups, logs, recovery checks. Без тихого root, разблокировки загрузчика, прошивки или стирания данных. Результат: воспроизводимый архив и отчёт проверки.

## F. System ROM track
AOSP/Soong/SystemUI/Settings/boot animation отдельно от APK. Device tree/vendor/kernel/VINTF/AVB и bootloader — обязательные блокирующие условия. APK не называется прошивкой.

## Merge protocol
1. Каждое направление изменяет только свой каталог/API.
2. Общие API и schema changes проверяются до merge.
3. Всё собирается в integration branch, не в main.
4. Formatting, unit tests, Gradle resource compile, APK assembly, archive integrity и module manifest checks.
5. Физический smoke test обязателен до заявления о готовом релизе.