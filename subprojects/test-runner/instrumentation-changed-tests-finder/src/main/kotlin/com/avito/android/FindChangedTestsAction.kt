package com.avito.android

import com.avito.impact.changes.ChangeType
import com.avito.impact.changes.ChangesDetector
import com.avito.impact.changes.GitChangesDetector
import com.avito.impact.changes.IgnoreSettings
import com.avito.logger.LoggerFactory
import com.avito.utils.rewriteNewLineList
import org.gradle.api.file.Directory
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFile
import java.io.File

internal class FindChangedTestsAction(
    private val rootDir: Directory,
    private val targetCommit: String,
    private val androidTestDir: DirectoryProperty,
    private val changedTestsFile: RegularFile,
    loggerFactory: LoggerFactory,
) {
    private val logger = loggerFactory.create("FindChangedTestsAction")

    fun execute() {

        val changesDetector: ChangesDetector = GitChangesDetector(
            projectRootDir = rootDir.asFile,
            targetCommit = targetCommit,
            ignoreSettings = IgnoreSettings(emptySet()),
        )

        val androidTestDir = androidTestDir.get().asFile

        changesDetector.computeChanges(
            targetDirectory = androidTestDir,
            excludedDirectories = emptyList()
        ).map { changedFiles ->
            changedFiles.asSequence()
                .filterNot { it.changeType == ChangeType.DELETED }
                .mapNotNull { it.file.testClassName(androidTestDir) }
                .distinct()
                .toList()
        }.fold(
            { changedTestNames ->
                changedTestsFile
                    .asFile
                    .rewriteNewLineList(changedTestNames)
            },
            { throwable ->
                logger.warn("Can't compute changed tests", throwable)
            }
        )
    }

    // Список избыточен: имена не-тестовых классов в нём остаются, как и у прежнего PSI-детектора.
    private fun File.testClassName(androidTestDir: File): String? {
        if (extension != "kt") return null
        val relativePath = relativeTo(androidTestDir).invariantSeparatorsPath
        val classPath = when {
            androidTestDir.name in sourceRoots -> relativePath
            relativePath.substringBefore('/') in sourceRoots -> relativePath.substringAfter('/')
            else -> return null
        }
        return classPath.removeSuffix(".kt").replace('/', '.')
    }

    private companion object {
        val sourceRoots = setOf("java", "kotlin")
    }
}
