package com.galaxycleaner.core.logic

/**
 * 빈 폴더 찾기(순수 로직).
 *
 * 파일 시스템을 순회하며 모은 "모든 폴더"와 "파일을 직접 담고 있는 폴더"를 받아,
 * 하위 폴더까지 통틀어 파일이 하나도 없는 폴더를 찾는다.
 */
object EmptyFolderFinder {

    /**
     * @param allDirs 스캔한 모든 폴더(상대 경로, 끝 슬래시 없음)
     * @param dirsWithFiles 파일을 직접 담고 있는 폴더
     * @return 빈 폴더 목록(하위 폴더 포함, 사전순)
     */
    fun findEmptyFolders(
        allDirs: Collection<String>,
        dirsWithFiles: Collection<String>,
    ): List<String> {
        val dirs = allDirs.map { it.trim().trimEnd('/') }
            .filter { it.isNotEmpty() }
            .distinct()
        val occupied = dirsWithFiles.map { it.trim().trimEnd('/') }.toSet()

        val empty = HashSet<String>()

        // 깊은 폴더부터 처리해, 자식이 모두 비었는지 위로 전파한다.
        dirs.sortedByDescending { depth(it) }.forEach { dir ->
            if (dir in occupied) return@forEach
            val hasNonEmptyChild = dirs.any { other ->
                other != dir && other.startsWith("$dir/") && other !in empty
            }
            if (!hasNonEmptyChild) empty += dir
        }

        return empty.sorted()
    }

    private fun depth(path: String): Int = path.count { it == '/' }
}
