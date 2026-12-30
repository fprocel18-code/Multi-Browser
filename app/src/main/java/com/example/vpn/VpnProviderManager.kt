package com.example.vpn

/**
 * Registro extensible de proveedores WireGuard basado exclusivamente en políticas reales verificadas.
 * No inventa APIs, servidores ni credenciales, y no realiza scraping de portales privados.
 */
class VpnProviderManager {

    fun getSupportedProviders(): List<VpnProviderInfo> = listOf(
        VpnProviderInfo(
            id = "manual",
            name = "Archivo .conf / Portapapeles",
            supportType = VpnProviderSupportType.LOCAL_IMPORT,
            freeTierSummary = "Importación directa sin límites",
            wireGuardNotes = "Importa cualquier archivo .conf oficial de WireGuard o pega el texto copiado.",
            officialUrl = ""
        ),
        VpnProviderInfo(
            id = "proton",
            name = "Proton VPN",
            supportType = VpnProviderSupportType.MANUAL_CONFIG_REQUIRED,
            freeTierSummary = "Plan gratuito sin límite de datos",
            wireGuardNotes = "No ofrece API pública para apps de terceros. Descarga tu archivo .conf desde account.protonvpn.com → Descargas → Configuración de WireGuard e impórtalo aquí.",
            officialUrl = "https://account.protonvpn.com/downloads"
        ),
        VpnProviderInfo(
            id = "windscribe",
            name = "Windscribe",
            supportType = VpnProviderSupportType.MANUAL_CONFIG_REQUIRED,
            freeTierSummary = "Hasta 10 GB/mes gratis con correo confirmado",
            wireGuardNotes = "No ofrece API pública anónima. El generador manual de archivos .conf WireGuard está disponible en el panel oficial según tu tipo de cuenta.",
            officialUrl = "https://windscribe.com/getconfig/wireguard"
        ),
        VpnProviderInfo(
            id = "hideme",
            name = "hide.me",
            supportType = VpnProviderSupportType.MANUAL_CONFIG_REQUIRED,
            freeTierSummary = "Plan gratuito disponible (enfoque en app oficial)",
            wireGuardNotes = "Sin API pública para apps externas. La disponibilidad de descarga manual .conf WireGuard depende del nivel de cuenta en su portal.",
            officialUrl = "https://member.hide.me/"
        ),
        VpnProviderInfo(
            id = "vpnbook",
            name = "VPNBook",
            supportType = VpnProviderSupportType.MANUAL_CONFIG_REQUIRED,
            freeTierSummary = "Gratis sin registro (configuraciones públicas)",
            wireGuardNotes = "Publica descargas .conf WireGuard directamente en su sitio oficial; las configuraciones rotan periódicamente. Impórtalas manualmente.",
            officialUrl = "https://www.vpnbook.com/freevpn",
            securityNote = "Servicio público financiado por anuncios: evita iniciar sesión en banca o cuentas sensibles."
        )
    )
}
