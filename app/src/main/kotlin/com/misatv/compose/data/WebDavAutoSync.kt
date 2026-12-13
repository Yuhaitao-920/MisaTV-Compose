package com.misatv.compose.data

import com.misatv.compose.RuntimeLog
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * v145 / issue #52：WebDAV 自动同步。
 *
 * 把「多端同步页」里的双向 LWW 合并逻辑抽成不依赖 Compose 的纯入口，
 * 供三处复用：① 手动「立即同步」按钮；② 冷启动时自动拉取；③ App 切后台时自动上传。
 *
 * 语义与手动同步完全一致：远端为空→上传本机包；远端为 SyncBundle→逐类 LWW 合并后
 * 回写收敛；远端为旧版 BackupPayload→导入并升级为同步包。全程 IO、失败以 Result 返回，
 * 进程内 Mutex 防并发（启动拉取与后台上传可能重叠），写运行日志便于真机排障。
 */
object WebDavAutoSync {
    private val mutex = Mutex()

    data class Outcome(
        val message: String,
        val changed: Boolean = false,
    )

    /** 配置是否齐备（开关 + 服务器地址）。 */
    fun isConfigured(prefs: Prefs): Boolean =
        prefs.webdavAutoSync && prefs.webdavUrl.isNotBlank()

    /**
     * 执行一次双向同步。返回 Result.success(Outcome) 表示流程走完（上传/合并/回写均已尝试），
     * Result.failure 表示网络或参数层面失败（未配置、连接失败等）。
     */
    suspend fun syncOnce(repo: Repository, pathOverride: String? = null): Result<Outcome> {
        val prefs = repo.prefs
        if (prefs.webdavUrl.isBlank()) return Result.failure(IllegalStateException("未配置 WebDAV 服务器"))
        val path = (pathOverride ?: prefs.webdavSyncPath).ifBlank { "/MisaTV/sync.json" }
        return mutex.withLock {
            runCatching {
                val fileUrl = WebDav.absoluteUrl(prefs.webdavUrl, path)
                val sync = SyncBundle
                val mine = sync.toJson(repo.buildSyncBundle())
                val remote = WebDav.getText(fileUrl, prefs.webdavUser, prefs.webdavPassword).getOrNull()
                val outcome: Outcome
                if (remote.isNullOrBlank()) {
                    val put = WebDav.putText(fileUrl, prefs.webdavUser, prefs.webdavPassword, mine)
                    if (put.isFailure) throw put.exceptionOrNull() ?: IllegalStateException("上传失败")
                    outcome = Outcome("已上传本机同步包到 WebDAV：$path")
                } else {
                    val parsed = sync.fromJson(remote)
                    if (parsed.isSuccess) {
                        val incoming = parsed.getOrThrow()
                        val report = repo.applySyncBundle(incoming)
                        val mergedJson = sync.toJson(repo.buildSyncBundle())
                        val put = WebDav.putText(fileUrl, prefs.webdavUser, prefs.webdavPassword, mergedJson)
                        val suffix = put.fold({ "，已回写远端" }, { "，回写失败：${it.message}" })
                        val from = if (report.remoteDevice.isNotBlank()) "（来自 ${report.remoteDevice}）" else ""
                        outcome = Outcome(report.summary + suffix + from, report.hasChanges)
                    } else {
                        // 远端是旧版整包备份 JSON：导入并升级为同步包。
                        val backup = BackupManager.parse(remote)
                        if (backup.isFailure) {
                            throw IllegalStateException("远端数据无法识别")
                        }
                        repo.applyBackup(backup.getOrThrow())
                        val put = WebDav.putText(fileUrl, prefs.webdavUser, prefs.webdavPassword, mine)
                        outcome = Outcome(
                            "远端为旧版备份，已导入" + put.fold({ "并升级为同步包" }, { "（回写失败：${it.message}）" }),
                            true,
                        )
                    }
                }
                prefs.webdavLastSync = System.currentTimeMillis()
                RuntimeLog.log("WebDavAutoSync", outcome.message)
                outcome
            }.onFailure { e ->
                RuntimeLog.warn("WebDavAutoSync", "同步失败：${e.message}")
            }
        }
    }
}
