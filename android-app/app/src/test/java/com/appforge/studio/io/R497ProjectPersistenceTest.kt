package com.appforge.studio.io

import com.appforge.studio.model.ProjectDraft
import org.junit.Assert.*
import org.junit.Test

class R497ProjectPersistenceTest {
    @Test fun preparedRustPathCannotReplaceOriginal() {
        val original = ProjectDraft(importedFolder="/files/projects/draft_a", startPage="/files/projects/draft_a/index.html",
            sourceUri="content://source/a", sourceLabel="cargo.zip")
        val prepared = original.copy(importedFolder="/files/rust-prepared-v1/work/source", startPage="index.html",
            sourceUri=null, sourceLabel="prepared", versionCode=8)
        val saved = R497ProjectPersistence.libraryDraft(original, prepared)
        assertEquals(original.importedFolder,saved.importedFolder)
        assertEquals(original.startPage,saved.startPage)
        assertEquals(original.sourceUri,saved.sourceUri)
        assertEquals(original.sourceLabel,saved.sourceLabel)
        assertEquals(8,saved.versionCode)
    }

    @Test fun buildSettingsRemainEffective() {
        val original = ProjectDraft(appName="Cargo")
        val effective = original.copy(appName="Cargo final", buildOutput="aab", sourceBuildEngine="webview-static")
        val saved = R497ProjectPersistence.libraryDraft(original,effective)
        assertEquals(effective.appName,saved.appName)
        assertEquals(effective.buildOutput,saved.buildOutput)
        assertEquals(effective.sourceBuildEngine,saved.sourceBuildEngine)
    }

    @Test fun persistenceNeverGrantsDependencyDownloadPermission() {
        val draft = ProjectDraft(allowDependencyDownloads=true)
        assertFalse(R497ProjectPersistence.libraryDraft(draft,draft).allowDependencyDownloads)
    }
}
