package com.nendo.argosy.data.emulator

import com.nendo.argosy.data.download.ZipExtractor
import com.nendo.argosy.data.local.dao.GameDao
import com.nendo.argosy.data.local.entity.GameEntity
import com.nendo.argosy.data.model.VariantCategory
import com.nendo.argosy.data.platform.PlatformFolderResolver
import com.nendo.argosy.data.storage.RomPathOwners
import com.nendo.argosy.util.Logger
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

private const val TAG = "BaseRomFileResolver"

/**
 * Resolves the file that is the game itself from the path the library recorded for it.
 *
 * A game's local path can land on an update, a dlc or a file inside a content subfolder, and on
 * title id platforms the largest file in the game's folder is the game. Launching and title id
 * extraction share this so they can never read different files for the same game.
 */
@Singleton
class BaseRomFileResolver @Inject constructor(
    private val gameDao: GameDao,
    private val platformFolderResolver: PlatformFolderResolver
) {
    /**
     * The base rom to launch in place of an update or DLC file. The base is stored as the game's
     * path except for a local-library game, whose path is never rewritten.
     */
    suspend fun resolve(game: GameEntity, romFile: File): File {
        val base = locate(game, romFile)
        if (base.absolutePath == romFile.absolutePath) return romFile
        if (game.source.isUserLibrary) {
            Logger.info(TAG, "launching ${base.name} for ${game.title}; its recorded ${romFile.name} stays as chosen")
            return base
        }
        Logger.info(TAG, "redirecting ${romFile.name} -> ${base.name} for ${game.title}")
        gameDao.updateLocalPath(game.id, base.absolutePath, game.source, game.fileOrigin)
        return base
    }

    /**
     * The base rom for [romFile], or [romFile] itself when there is nothing better. A file another
     * game references is never elected. A Switch add-on with no base in its folder takes one from
     * the platform roots.
     */
    suspend fun locate(game: GameEntity, romFile: File): File {
        val excluded = game.platformSlug in VariantCategory.TITLE_ID_PLATFORMS
        val parent = romFile.parentFile ?: return romFile
        val inContentSubfolder = parent.name.lowercase() in ZipExtractor.ADDON_FOLDERS
        if (!excluded && !inContentSubfolder && !isUpdateOrDlc(romFile.name)) return romFile
        val gameFolder = if (inContentSubfolder) {
            parent.parentFile ?: return romFile
        } else {
            parent
        }
        val switchAddonId = SwitchTitleId.of(romFile.name)
            ?.takeIf { game.platformSlug == SWITCH && !SwitchTitleId.isBase(it) }
        if (platformFolderResolver.isPlatformRoot(gameFolder, game.platformId, game.platformSlug)) {
            return switchAddonId?.let { switchBaseInRoots(game, romFile, it) } ?: romFile
        }
        val owners = RomPathOwners.load(gameDao)
        val candidates = (gameFolder.listFiles()?.filter { it.isFile } ?: return romFile)
            .filterNot { isUpdateOrDlc(it.name) || isSwitchAddon(game, it.name) }
            .filterNot { owners.isOwnedByOtherThan(it.absolutePath, game.id) }
        val base = if (excluded) {
            candidates.maxByOrNull { it.length() }
        } else {
            candidates.firstOrNull { it.extension.equals("m3u", ignoreCase = true) }
                ?: candidates.maxByOrNull { it.length() }
        }
        return base
            ?: switchAddonId?.let { switchBaseInRoots(game, romFile, it) }
            ?: romFile
    }

    private fun isSwitchAddon(game: GameEntity, fileName: String): Boolean =
        game.platformSlug == SWITCH && SwitchTitleId.of(fileName)?.let { !SwitchTitleId.isBase(it) } == true

    private suspend fun switchBaseInRoots(game: GameEntity, addon: File, addonId: Long): File? {
        val roots = platformFolderResolver.romRootsForPlatform(game.platformId, game.platformSlug)
        val owners = RomPathOwners.load(gameDao)
        val baseId = SwitchTitleId.baseOf(addonId)
        val prefix = SwitchTitleId.namePrefix(addon.name)
        val files = roots.flatMap { root -> root.listFiles()?.filter { it.isFile }.orEmpty() }
            .filter { it.extension.lowercase() in SwitchTitleId.CONTAINER_EXTENSIONS }
            .filterNot { owners.isOwnedByOtherThan(it.absolutePath, game.id) }
        return files.filter { SwitchTitleId.of(it.name) == baseId }.maxByOrNull { it.length() }
            ?: files.filter {
                SwitchTitleId.of(it.name) == null &&
                    prefix.isNotEmpty() &&
                    SwitchTitleId.namePrefix(it.name).equals(prefix, ignoreCase = true)
            }.maxByOrNull { it.length() }
    }

    private fun isUpdateOrDlc(fileName: String): Boolean {
        val stem = fileName.substringBeforeLast('.')
        return UPDATE_DLC_TAG.containsMatchIn(stem) || UPDATE_DLC_SUFFIX.containsMatchIn(stem)
    }

    private companion object {
        const val SWITCH = "switch"
        val UPDATE_DLC_SUFFIX = Regex("(?i)[ _-]+(update|dlc)([ _-]?\\d+)?$")
        val UPDATE_DLC_TAG = Regex("(?i)\\[(upd|update|dlc)]")
    }
}
