package it.zteband.manager.data

import it.zteband.manager.zte.AppBackupConfig
import it.zteband.manager.zte.BandPreset
import it.zteband.manager.zte.RouterProfile

/**
 * Pure-Kotlin JSON serializer/parser for app backups (routers + presets).
 */
object ConfigBackupCodec {

    fun encode(backup: AppBackupConfig, includePasswords: Boolean = true): String {
        val sb = StringBuilder()
        sb.append("{\n")
        sb.append("  \"version\": 1,\n")
        sb.append("  \"activeRouterId\": ").append(JsonCodec.quote(backup.activeRouterId)).append(",\n")
        sb.append("  \"routers\": [\n")
        backup.routers.forEachIndexed { idx, r ->
            sb.append("    {\n")
            sb.append("      \"id\": ").append(JsonCodec.quote(r.id)).append(",\n")
            sb.append("      \"nickname\": ").append(JsonCodec.quote(r.nickname)).append(",\n")
            sb.append("      \"baseUrl\": ").append(JsonCodec.quote(r.baseUrl)).append(",\n")
            sb.append("      \"username\": ").append(JsonCodec.quote(r.username)).append(",\n")
            val pwd = if (includePasswords && r.rememberPassword) r.password else ""
            sb.append("      \"password\": ").append(JsonCodec.quote(pwd)).append(",\n")
            sb.append("      \"rememberPassword\": ").append(r.rememberPassword).append("\n")
            sb.append("    }").append(if (idx < backup.routers.lastIndex) "," else "").append("\n")
        }
        sb.append("  ],\n")
        sb.append("  \"presets\": [\n")
        backup.presets.forEachIndexed { idx, p ->
            sb.append("    {\n")
            sb.append("      \"id\": ").append(JsonCodec.quote(p.id)).append(",\n")
            sb.append("      \"name\": ").append(JsonCodec.quote(p.name)).append(",\n")
            sb.append("      \"expression\": ").append(JsonCodec.quote(p.expression)).append(",\n")
            sb.append("      \"force4G\": ").append(p.force4G).append("\n")
            sb.append("    }").append(if (idx < backup.presets.lastIndex) "," else "").append("\n")
        }
        sb.append("  ]\n")
        sb.append("}")
        return sb.toString()
    }

    fun decode(json: String): AppBackupConfig {
        val root = JsonCodec.parseObject(json)
        val activeId = (root["activeRouterId"] as? String).orEmpty()

        val routersRaw = (root["routers"] as? List<*>) ?: emptyList<Any?>()
        val routers = routersRaw.mapNotNull { item ->
            val obj = item as? Map<*, *> ?: return@mapNotNull null
            val id = (obj["id"] as? String)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            RouterProfile(
                id = id,
                nickname = (obj["nickname"] as? String)?.takeIf { it.isNotBlank() } ?: "Router",
                baseUrl = (obj["baseUrl"] as? String)?.takeIf { it.isNotBlank() } ?: "http://192.168.0.1",
                username = (obj["username"] as? String)?.takeIf { it.isNotBlank() } ?: "admin",
                password = (obj["password"] as? String) ?: "",
                rememberPassword = (obj["rememberPassword"] as? Boolean) ?: true
            )
        }

        val presetsRaw = (root["presets"] as? List<*>) ?: emptyList<Any?>()
        val presets = presetsRaw.mapNotNull { item ->
            val obj = item as? Map<*, *> ?: return@mapNotNull null
            val name = (obj["name"] as? String)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val expr = (obj["expression"] as? String)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            BandPreset(
                id = (obj["id"] as? String)?.takeIf { it.isNotBlank() } ?: "preset_${name.hashCode()}",
                name = name,
                expression = expr,
                force4G = (obj["force4G"] as? Boolean) ?: false
            )
        }

        if (routers.isEmpty() && presets.isEmpty()) {
            throw IllegalArgumentException("File di configurazione non valido o vuoto.")
        }

        val resolvedActiveId = routers.firstOrNull { it.id == activeId }?.id
            ?: routers.firstOrNull()?.id
            ?: ""

        return AppBackupConfig(
            activeRouterId = resolvedActiveId,
            routers = routers,
            presets = presets
        )
    }
}
