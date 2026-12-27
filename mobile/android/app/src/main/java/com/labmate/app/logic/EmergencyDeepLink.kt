package com.labmate.app.logic

data class EmergencyDeepLink(
    val projectId: String,
    val noteIndex: Int
) {

    companion object {
        const val SCHEME = "labmate"
        const val HOST = "project"
        const val NOTE_SEGMENT = "note"
        const val MAX_PROJECT_ID_LENGTH = 128
        const val MAX_NOTE_INDEX_DIGITS = 10

        private val PROJECT_ID_REGEX = Regex("[A-Za-z0-9_.-]+")
        private val NOTE_INDEX_REGEX = Regex("[0-9]+")

        fun parse(uriString: String?): EmergencyDeepLink? {
            if (uriString.isNullOrEmpty()) return null

            val schemeEnd = uriString.indexOf("://")
            if (schemeEnd <= 0) return null
            if (uriString.substring(0, schemeEnd) != SCHEME) return null

            val path = uriString
                .substring(schemeEnd + 3)
                .substringBefore('#')
                .substringBefore('?')

            val segments = path.split('/')
            if (segments.size != 4) return null
            if (segments[0] != HOST) return null

            val projectId = segments[1]
            if (!isValidProjectId(projectId)) return null

            if (segments[2] != NOTE_SEGMENT) return null

            val rawNoteIndex = segments[3]
            if (rawNoteIndex.length > MAX_NOTE_INDEX_DIGITS) return null
            if (!NOTE_INDEX_REGEX.matches(rawNoteIndex)) return null
            val noteIndex = rawNoteIndex.toIntOrNull() ?: return null

            return EmergencyDeepLink(projectId, noteIndex)
        }

        fun isValidProjectId(projectId: String): Boolean =
            projectId.isNotEmpty() &&
                projectId.length <= MAX_PROJECT_ID_LENGTH &&
                projectId != "." &&
                !projectId.contains("..") &&
                PROJECT_ID_REGEX.matches(projectId)
    }
}
