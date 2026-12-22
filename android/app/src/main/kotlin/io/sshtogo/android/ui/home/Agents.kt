package io.sshtogo.android.ui.home

/**
 * Agent presets for the New Session sheet. Commands, flags and the way the
 * dangerous flag is added and removed match NS_AGENTS in newsession.jsx.
 */
enum class Agent(
    val label: String,
    val command: String,
    val flag: String,
    private val aliases: List<String>,
    val effect: String,
) {
    CLAUDE(
        "Claude", "claude --name \$name", "--dangerously-skip-permissions", emptyList(),
        "Skips every permission prompt",
    ),
    OPENCODE(
        "OpenCode", "opencode --session ses_\$name", "--auto", emptyList(),
        "Approves everything your config does not explicitly deny",
    ),
    CODEX(
        "Codex", "codex \"/rename \$name\"", "--dangerously-bypass-approvals-and-sandbox", listOf("--yolo"),
        "Skips every prompt and turns off the sandbox",
    );

    private val program get() = name.lowercase()
    private val flagRegex
        get() = Regex("\\s+(?:" + (aliases + flag).joinToString("|") { Regex.escape(it) } + ")(?=\\s|$)")

    fun isDangerous(command: String): Boolean = flagRegex.containsMatchIn(command)

    fun setDangerous(command: String, on: Boolean): String {
        val bare = command.trim().replace(flagRegex, "")
        return if (on) program + " " + flag + bare.removePrefix(program) else bare
    }

    companion object {
        /** The agent a command starts, or null. */
        fun of(command: String): Agent? {
            val program = command.trim().split(Regex("\\s+")).first()
            return entries.firstOrNull { it.program == program }
        }
    }
}
