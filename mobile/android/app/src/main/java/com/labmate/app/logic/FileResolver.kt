package com.labmate.app.logic

import com.labmate.app.data.LabMateRepository
import com.labmate.app.data.Project
import com.labmate.app.data.ProjectFile
import java.io.File
import java.time.Instant

object FileResolver {

    sealed class Result {
        data class Ready(val file: File, val note: String? = null) : Result()
        data class NeedsDriveDownload(val driveId: String, val suggestedName: String) : Result()
        data class Failed(val reason: String) : Result()
    }

    suspend fun resolveLocal(
        file: ProjectFile,
        project: Project,
        driveManager: DriveManager?,
        repo: LabMateRepository
    ): Result {
        val path: String? = file.path
        if (path != null && PathUtil.isUsableLocalPath(path)) {
            markOpened(file)
            return Result.Ready(File(path))
        }

        if (!path.isNullOrBlank()) {
            val candidate = localCandidate(path, file.name, project, repo)
            if (candidate != null && candidate.isFile) {
                markOpened(file)
                return Result.Ready(candidate)
            }
        }

        // Yerel ad veya uploads dizinindeki dosyayi kontrol et
        val projectFilesDir = try { repo.getProjectFilesDirectory(project.id) } catch (_: Exception) { null }
        if (projectFilesDir != null) {
            val adIleAday = File(projectFilesDir, PathUtil.sanitizeName(file.name))
            if (adIleAday.isFile) {
                markOpened(file)
                return Result.Ready(adIleAday)
            }
            val uploadsDir = File(projectFilesDir.parentFile, "uploads")
            val uploadAday = File(uploadsDir, PathUtil.sanitizeName(file.name))
            if (uploadAday.isFile) {
                markOpened(file)
                return Result.Ready(uploadAday)
            }
        }

        var driveId = file.driveId?.takeIf { it.isNotBlank() }

        // DriveId eksikse (örn. masaüstünden klasör olarak yüklenmiş) ve Drive hazirsa, Drive'da ara
        if (driveId == null && driveManager != null && driveManager.isReady()) {
            driveId = searchDriveForFile(file, project, driveManager)
            if (driveId != null) {
                file.driveId = driveId
            }
        }

        if (driveId == null) {
            return Result.Failed("Dosya yolu geçersiz (başka cihazdan gelmiş olabilir)")
        }
        if (driveManager != null && driveManager.isReady()) {
            return Result.NeedsDriveDownload(driveId, file.name)
        }
        return Result.Failed("Dosya diskte yok ve Drive'dan da indirilemedi")
    }

    private suspend fun resolveFolderDriveId(
        folderId: String?,
        project: Project,
        driveManager: DriveManager
    ): String? {
        if (folderId.isNullOrBlank()) return project.sharedDriveFolderId?.takeIf { it.isNotBlank() }
        val folder = project.dosyalar.find { it.id == folderId && it.type == "folder" }
            ?: return project.sharedDriveFolderId?.takeIf { it.isNotBlank() }
        folder.driveId?.takeIf { it.isNotBlank() }?.let { return it }

        val parentDriveId = resolveFolderDriveId(folder.parent, project, driveManager)
        val found = driveManager.findFileByName(folder.name, parentDriveId)
        if (found != null) {
            folder.driveId = found
            return found
        }
        return parentDriveId
    }

    private suspend fun searchDriveForFile(
        file: ProjectFile,
        project: Project,
        driveManager: DriveManager
    ): String? {
        return try {
            // 1. Klasör hiyerarşisi üzerinden hedef klasörü çöz ve içinde ara
            val targetFolderDriveId = resolveFolderDriveId(file.parent, project, driveManager)
            if (targetFolderDriveId != null) {
                val found = driveManager.findFileByName(file.name, targetFolderDriveId)
                if (found != null) return found
            }

            // 2. Proje paylaşılan klasöründe ara
            val sfid = project.sharedDriveFolderId?.takeIf { it.isNotBlank() }
            if (sfid != null && sfid != targetFolderDriveId) {
                val found = driveManager.findFileByName(file.name, sfid)
                if (found != null) return found
            }

            // 3. Drive genelinde dosya adıyla ara
            driveManager.findFileByName(file.name, null)
        } catch (_: Exception) {
            null
        }
    }

    fun markOpened(file: ProjectFile) {
        file.lastOpenedAt = Instant.now().toString()
        file.accessCount += 1
    }

    suspend fun download(
        file: ProjectFile,
        project: Project,
        driveManager: DriveManager?,
        repo: LabMateRepository
    ): File? {
        val driveId = file.driveId?.takeIf { it.isNotBlank() } ?: return null
        if (driveManager == null || !driveManager.isReady()) return null

        val target = localCandidate(file.path, file.name, project, repo) ?: return null
        try {
            target.parentFile?.mkdirs()
            if (!driveManager.downloadFile(driveId, target)) return null
        } catch (e: Exception) {
            if (com.labmate.app.BuildConfig.DEBUG) android.util.Log.e("FileResolver", e.message, e)
            return null
        }

        file.path = target.path
        file.isEvicted = false
        markOpened(file)
        return target
    }

    private fun localCandidate(path: String, name: String, project: Project, repo: LabMateRepository): File? {
        return try {
            PathUtil.localCacheTarget(path, name, repo.getProjectFilesDirectory(project.id))
        } catch (e: Exception) {
            null
        }
    }
}
