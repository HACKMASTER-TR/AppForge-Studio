package com.appforge.studio.io

import com.appforge.studio.model.ProjectDraft

/** Build workspaces are derived artifacts, never the library's canonical source. */
internal object R497ProjectPersistence {
    fun libraryDraft(original: ProjectDraft, effective: ProjectDraft): ProjectDraft =
        effective.copy(
            importedFolder = original.importedFolder,
            startPage = original.startPage,
            sourceUri = original.sourceUri,
            sourceLabel = original.sourceLabel,
            allowDependencyDownloads = false
        )
}
