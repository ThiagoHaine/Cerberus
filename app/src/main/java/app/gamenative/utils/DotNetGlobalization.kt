package app.gamenative.utils

import com.winlator.core.envvars.EnvVars

/**
 * Wine's builtin `icu.dll` forwards to `icuuc68.dll`, which this Proton build
 * does not ship. .NET Core then aborts during globalization, before a window
 * exists. NLS keeps culture support through Wine and skips that ICU load.
 * A container that already sets USENLS or INVARIANT keeps its own choice.
 */
object DotNetGlobalization {
    const val USENLS = "DOTNET_SYSTEM_GLOBALIZATION_USENLS"
    const val INVARIANT = "DOTNET_SYSTEM_GLOBALIZATION_INVARIANT"

    fun applyIfUnset(envVars: EnvVars) {
        if (envVars.has(USENLS) || envVars.has(INVARIANT)) return
        envVars.put(USENLS, "1")
    }
}
