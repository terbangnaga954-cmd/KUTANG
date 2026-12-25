package com.studio.httpcustom.core

data class ParsedConfig(
    val host: String,
    val port: Int,
    val portRange: String?,
    val user: String,
    val pass: String
)

object ConfigParser {
    fun parse(raw: String): Result<ParsedConfig> {
        val cleaned = raw.trim()
        val atIndex = cleaned.lastIndexOf('@')
        if (atIndex <= 0) {
            return Result.failure(IllegalArgumentException("Format harus host:port@user:pass"))
        }

        val hostPart = cleaned.substring(0, atIndex)
        val authPart = cleaned.substring(atIndex + 1)

        val colonHost = hostPart.lastIndexOf(':')
        val colonAuth = authPart.indexOf(':')
        if (colonHost <= 0 || colonAuth <= 0) {
            return Result.failure(IllegalArgumentException("Host/port atau user/pass tidak lengkap"))
        }

        val host = hostPart.substring(0, colonHost).trim()
        val portRaw = hostPart.substring(colonHost + 1).trim()
        val user = authPart.substring(0, colonAuth).trim()
        val pass = authPart.substring(colonAuth + 1)

        if (host.isEmpty() || user.isEmpty() || pass.isEmpty()) {
            return Result.failure(IllegalArgumentException("Host, username, atau password kosong"))
        }

        return if (portRaw.contains('-')) {
            val parts = portRaw.split('-', limit = 2)
            val start = parts[0].toIntOrNull()
            val end = parts[1].toIntOrNull()
            if (start == null || end == null || start !in 1..65535 || end !in start..65535) {
                Result.failure(IllegalArgumentException("Rentang port tidak valid: $portRaw"))
            } else {
                Result.success(
                    ParsedConfig(
                        host = host,
                        port = 22,
                        portRange = "$start-$end",
                        user = user,
                        pass = pass
                    )
                )
            }
        } else {
            val port = portRaw.toIntOrNull()
            if (port == null || port !in 1..65535) {
                Result.failure(IllegalArgumentException("Port tidak valid: $portRaw"))
            } else {
                Result.success(
                    ParsedConfig(
                        host = host,
                        port = port,
                        portRange = null,
                        user = user,
                        pass = pass
                    )
                )
            }
        }
    }
}
