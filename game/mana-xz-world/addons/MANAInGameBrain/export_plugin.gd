@tool
extends EditorPlugin

var export_plugin: AndroidExportPlugin

func _enter_tree() -> void:
    export_plugin = AndroidExportPlugin.new()
    add_export_plugin(export_plugin)

func _exit_tree() -> void:
    remove_export_plugin(export_plugin)
    export_plugin = null

class AndroidExportPlugin extends EditorExportPlugin:
    var _plugin_name := "MANAInGameBrain"

    func _supports_platform(platform) -> bool:
        return platform is EditorExportPlatformAndroid

    func _get_android_libraries(platform, debug: bool) -> PackedStringArray:
        if debug:
            return PackedStringArray([_plugin_name + "/bin/debug/" + _plugin_name + "-debug.aar"])
        return PackedStringArray([_plugin_name + "/bin/release/" + _plugin_name + "-release.aar"])

    func _get_android_dependencies(platform, debug: bool) -> PackedStringArray:
        return PackedStringArray([
            "com.google.ai.edge.litertlm:litertlm-android:0.16.1",
            "org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0"
        ])

    func _get_name() -> String:
        return _plugin_name
