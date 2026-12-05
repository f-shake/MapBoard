package com.fshake.mapboard.data.project

import com.fshake.mapboard.data.AppFiles
import java.io.File

/**
 * A2 用到的全部路径，集中一处。
 *
 * 主构造器接收两个目录，纯 JVM 单测可以给临时目录；Android 侧用 [AppFiles] 构造。
 * 目录结构见 A2 计划 §3.5：
 *
 * ```
 * data/project/             layers.json + layers.geodatabase（导入后）
 * data/import-tmp/          导入临时目录（成功后删除）
 * data/project.old/         替换时的回滚点（成功后删除）
 * data/project.meta.json    工程名与导入时间
 * prefs/layer-prefs.json    图层偏好
 * prefs/settings.json       设置
 * ```
 */
class ProjectPaths(
    val dataDir: File,
    val prefsDir: File,
) {
    constructor(appFiles: AppFiles) : this(appFiles.data, appFiles.prefs)

    val root: File get() = File(dataDir, PROJECT_DIR)
    val layersJson: File get() = File(root, LAYERS_JSON)
    val geodatabase: File get() = File(root, GEODATABASE)
    val importTmpRoot: File get() = File(dataDir, "import-tmp")
    val backupRoot: File get() = File(dataDir, "project.old")
    val metaFile: File get() = File(dataDir, "project.meta.json")
    val layerPrefsFile: File get() = File(prefsDir, "layer-prefs.json")
    val settingsFile: File get() = File(prefsDir, "settings.json")

    fun ensure() {
        dataDir.mkdirs()
        prefsDir.mkdirs()
        importTmpRoot.mkdirs()
    }

    /** 删掉上次导入中途留下的临时目录（进程被杀时会有残留）。 */
    fun cleanupImportTmp() {
        importTmpRoot.listFiles()?.forEach { it.deleteRecursively() }
    }

    companion object {
        const val PROJECT_DIR = "project"
        const val LAYERS_JSON = "layers.json"
        const val GEODATABASE = "layers.geodatabase"
    }
}
