package io.github.deskezz_exe.reanyphone.terminal

import io.github.deskezz_exe.reanyphone.linux.LinuxPaths
import java.io.File

/** The terminal in a web page, inside Linux: a small server for one program and xterm.js. */
object TerminalPage {
    const val DIR = "/opt/reanyphone-terminal"
    private val FILES = listOf(
        "server.py", "index.html", "client.js", "xterm.js", "xterm.css", "addon-fit.js", "addon-web-links.js",
    )

    /** Written on every start, so that an update of the app brings its terminal along. */
    fun install(paths: LinuxPaths, asset: (String) -> ByteArray) {
        val folder = File(paths.rootfs, DIR.removePrefix("/"))
        folder.mkdirs()
        FILES.forEach { File(folder, it).writeBytes(asset("terminal/$it")) }
    }

    /** The command that shows a program in the terminal page; the program and its arguments follow it. */
    fun command(port: Int, token: String) = "python3 $DIR/server.py --port $port --token $token --root $DIR --"

    /** The address of the page, with the token it signs in with. */
    fun url(port: Int, token: String) = "http://127.0.0.1:$port/?t=$token"
}
