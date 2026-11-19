package com.dlawregiets.baassh.core.terminal

/** Deterministic P1 demo output: truecolor, wide characters, and a Kitty PNG. */
object TerminalDemo {
    private const val ESC = "\u001b"

    val text: String = buildString {
        append(ESC).append("[2J").append(ESC).append("[H")
        append(ESC).append("[1;38;2;37;230;255mBaaSSH").append(ESC).append("[0m")
        append("  ").append(ESC).append("[38;2;255;61;219mterminal spike").append(ESC).append("[0m\r\n")
        append(ESC).append("[38;2;139;155;180mlibghostty-vt 1.0.1 · native render state").append(ESC).append("[0m\r\n")
        append("\r\n")
        append(ESC).append("[38;2;166;255;61m●").append(ESC).append("[0m truecolor   ")
        append(ESC).append("[38;2;255;176;32m●").append(ESC).append("[0m wide 界  ")
        append(ESC).append("[38;2;255;84;112m●").append(ESC).append("[0m cursor\r\n")
        append(ESC).append("[38;2;107;184;255m→").append(ESC).append("[0m native JNI bridge\r\n")
        append("\r\n")
        append(ESC).append("[38;2;139;155;180mKitty image below is a 64×64 PNG decoded by stb_image").append(ESC).append("[0m\r\n")
        append("\r\n")
    }

    /** 64x64 PNG used by the P1 visual spike. */
    private const val DEMO_PNG =
        "iVBORw0KGgoAAAANSUhEUgAAAEAAAABACAYAAACqaXHeAAAAnElEQVR42u3bIRKAIBAFUJJBi0YP4DG8/yHsXgNHZygWG+vACz9AYIYXdgNsGsY539nO/KSsW837nql7gLLRawCoAQAAAAAAAAAAAAAAAAAAAACArwOmZf11AAAAAAAAAAAAANQCiH7aAgAAgCIIAAAAAACiAPJ+hAYAAAAAAGiDAAAAAACgDoAfIgAAAAAAAIDJUZOjJkfVgCYALo5PY8ngQhUfAAAAAElFTkSuQmCC"

    /** 1x1 red PNG used by the automated Kitty protocol gate. */
    const val ONE_PIXEL_RED_PNG =
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP4z8DwHwAFAAH/VscvDQAAAABJRU5ErkJggg=="

    fun imageSequence(): String =
        ESC + "_Ga=T,f=100,q=2;" + DEMO_PNG + ESC + "\\" +
            ESC + "[15;1H"

    fun onePixelImageSequence(): String =
        ESC + "_Ga=T,f=100,i=99,q=2;" + ONE_PIXEL_RED_PNG + ESC + "\\"
}
