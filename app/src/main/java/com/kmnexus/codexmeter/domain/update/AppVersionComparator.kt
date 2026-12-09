package com.kmnexus.codexmeter.domain.update

object AppVersionComparator {
    fun isRemoteVersionNewer(currentVersionName: String, remoteVersionName: String): Boolean {
        val current = AppVersion.parse(currentVersionName) ?: return false
        val remote = AppVersion.parse(remoteVersionName) ?: return false
        return remote > current
    }
}

private data class AppVersion(
    private val parts: List<Int>,
    private val preRelease: List<String>,
) : Comparable<AppVersion> {
    override fun compareTo(other: AppVersion): Int {
        val coreComparison = compareCore(other.parts)
        if (coreComparison != 0) return coreComparison
        return comparePreRelease(preRelease, other.preRelease)
    }

    private fun compareCore(otherParts: List<Int>): Int {
        val maxSize = maxOf(parts.size, otherParts.size)
        for (index in 0 until maxSize) {
            val left = parts.getOrElse(index) { 0 }
            val right = otherParts.getOrElse(index) { 0 }
            if (left != right) return left.compareTo(right)
        }
        return 0
    }

    companion object {
        private const val DEBUG_SUFFIX = "debug"

        fun parse(rawVersionName: String): AppVersion? {
            val trimmed = rawVersionName.trim()
            val withoutPrefix = if (trimmed.startsWith('v') || trimmed.startsWith('V')) {
                trimmed.substring(1)
            } else {
                trimmed
            }
            val withoutBuild = withoutPrefix.substringBefore('+').trim()
            val dashIndex = withoutBuild.indexOf('-')
            val base = (if (dashIndex >= 0) withoutBuild.substring(0, dashIndex) else withoutBuild).trim()
            val rawPreRelease = if (dashIndex >= 0) withoutBuild.substring(dashIndex + 1).trim() else ""
            if (base.isBlank()) return null
            val parsedParts = base.split('.')
                .map { part -> part.takeIf { it.all(Char::isDigit) && it.isNotBlank() }?.toIntOrNull() }
            if (parsedParts.any { it == null }) return null
            val preReleaseParts = rawPreRelease
                .split('.')
                .filter { it.isNotBlank() && !it.equals(DEBUG_SUFFIX, ignoreCase = true) }
            return AppVersion(parts = parsedParts.filterNotNull(), preRelease = preReleaseParts)
        }

        private fun comparePreRelease(left: List<String>, right: List<String>): Int =
            when {
                left.isEmpty() && right.isEmpty() -> 0
                left.isEmpty() -> 1
                right.isEmpty() -> -1
                else -> (0 until maxOf(left.size, right.size))
                    .asSequence()
                    .map { index ->
                        val a = left.getOrNull(index)
                        val b = right.getOrNull(index)
                        when {
                            a == null -> -1
                            b == null -> 1
                            else -> compareIdentifier(a, b)
                        }
                    }
                    .firstOrNull { it != 0 } ?: 0
            }

        private fun compareIdentifier(left: String, right: String): Int {
            val leftNum = left.toIntOrNull()
            val rightNum = right.toIntOrNull()
            return when {
                leftNum != null && rightNum != null -> leftNum.compareTo(rightNum)
                leftNum != null -> -1
                rightNum != null -> 1
                else -> left.compareTo(right)
            }
        }
    }
}
