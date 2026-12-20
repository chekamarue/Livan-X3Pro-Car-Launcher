package app.x3pro.link

import java.io.File
import java.nio.file.Files

/** Fresh temp dir for headless tests that need a real log directory (mocked Context). */
fun createTempDir(): File = Files.createTempDirectory("x3pro-test").toFile()