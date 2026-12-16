package app.sideline.detekt

import java.nio.file.FileSystems
import java.nio.file.PathMatcher

// A matcher for a glob such as '**/core/src/main/**', to test a file's absolute path with.
internal fun globMatcher(glob: String): PathMatcher = FileSystems.getDefault().getPathMatcher("glob:$glob")
