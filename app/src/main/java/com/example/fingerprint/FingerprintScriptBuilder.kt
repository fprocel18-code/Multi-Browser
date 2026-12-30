package com.example.fingerprint

import com.example.data.model.BrowserProfile

/**
 * Construye el script JavaScript de protección y suplantación de huella digital (fingerprint)
 * que se inyecta al inicio del documento (antes de que se ejecute cualquier script de la página).
 */
object FingerprintScriptBuilder {

    fun buildInjectionScript(profile: BrowserProfile): String {
        val uaEscaped = escapeJs(profile.customUserAgent)
        val platformEscaped = escapeJs(profile.platform)
        val localeEscaped = escapeJs(profile.locale)
        val languagesJson = profile.languagesCsv
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString(",") { "\"${escapeJs(it)}\"" }
        val tzEscaped = escapeJs(profile.timezoneId)
        val webglVendorEscaped = escapeJs(profile.webglVendor)
        val webglRendererEscaped = escapeJs(profile.webglRenderer)

        return """
            (function() {
                'use strict';
                if (window.__perfilFpApplied === '${profile.fingerprintHash}') return;
                window.__perfilFpApplied = '${profile.fingerprintHash}';

                const defineProp = (obj, prop, getter) => {
                    try {
                        Object.defineProperty(obj, prop, {
                            get: getter,
                            configurable: true
                        });
                    } catch (_) {}
                };

                // 1. Navigator properties
                const navProto = Object.getPrototypeOf(navigator);
                defineProp(navProto, 'userAgent', () => '$uaEscaped');
                defineProp(navProto, 'appVersion', () => '$uaEscaped'.replace(/^Mozilla\//, ''));
                defineProp(navProto, 'platform', () => '$platformEscaped');
                defineProp(navProto, 'language', () => '$localeEscaped');
                defineProp(navProto, 'languages', () => Object.freeze([$languagesJson]));
                defineProp(navProto, 'hardwareConcurrency', () => ${profile.hardwareConcurrency});
                defineProp(navProto, 'deviceMemory', () => ${profile.deviceMemoryGb});
                defineProp(navProto, 'maxTouchPoints', () => ${profile.maxTouchPoints});
                defineProp(navProto, 'webdriver', () => false);
                defineProp(navProto, 'vendor', () => 'Google Inc.');

                // 2. Screen & Viewport metrics
                const screenProto = Object.getPrototypeOf(screen);
                defineProp(screenProto, 'width', () => ${profile.screenWidth});
                defineProp(screenProto, 'height', () => ${profile.screenHeight});
                defineProp(screenProto, 'availWidth', () => ${profile.screenWidth});
                defineProp(screenProto, 'availHeight', () => ${profile.screenHeight - 48});
                defineProp(screenProto, 'colorDepth', () => ${profile.colorDepth});
                defineProp(screenProto, 'pixelDepth', () => ${profile.colorDepth});
                try {
                    Object.defineProperty(window, 'devicePixelRatio', {
                        get: () => ${profile.devicePixelRatio},
                        configurable: true
                    });
                } catch (_) {}

                // 3. Timezone & Locale Intl spoofing
                try {
                    const origResolvedOptions = Intl.DateTimeFormat.prototype.resolvedOptions;
                    Intl.DateTimeFormat.prototype.resolvedOptions = function() {
                        const opts = origResolvedOptions.apply(this, arguments);
                        opts.timeZone = '$tzEscaped';
                        opts.locale = '$localeEscaped';
                        return opts;
                    };
                    Date.prototype.getTimezoneOffset = function() {
                        return ${profile.timezoneOffsetMinutes};
                    };
                } catch (_) {}

                // 4. Deterministic Canvas Fingerprint Perturbation (per-profile seed)
                try {
                    const seed = ${profile.canvasNoiseSeed};
                    const applyNoise = (canvas) => {
                        const w = canvas.width;
                        const h = canvas.height;
                        if (w === 0 || h === 0 || w > 1024 || h > 1024) return;
                        const ctx = canvas.getContext('2d');
                        if (!ctx) return;
                        try {
                            const imageData = ctx.getImageData(0, 0, Math.min(w, 16), Math.min(h, 16));
                            const data = imageData.data;
                            if (data.length >= 4) {
                                const idx = ((seed % Math.max(1, (data.length / 4))) | 0) * 4;
                                const delta = (seed % 3) + 1;
                                data[idx] = (data[idx] ^ delta) & 0xFF;
                                data[idx + 1] = (data[idx + 1] ^ ((seed >> 2) & 0x03)) & 0xFF;
                                ctx.putImageData(imageData, 0, 0);
                            }
                        } catch (_) {}
                    };

                    const origToDataURL = HTMLCanvasElement.prototype.toDataURL;
                    HTMLCanvasElement.prototype.toDataURL = function() {
                        applyNoise(this);
                        return origToDataURL.apply(this, arguments);
                    };

                    const origToBlob = HTMLCanvasElement.prototype.toBlob;
                    HTMLCanvasElement.prototype.toBlob = function() {
                        applyNoise(this);
                        return origToBlob.apply(this, arguments);
                    };
                } catch (_) {}

                // 5. WebGL Vendor & Renderer spoofing
                try {
                    const patchWebGL = (proto) => {
                        if (!proto || !proto.getParameter) return;
                        const origGetParameter = proto.getParameter;
                        proto.getParameter = function(param) {
                            // UNMASKED_VENDOR_WEBGL (0x9245) / VENDOR (0x1F00)
                            if (param === 0x9245 || param === 0x1F00) return '$webglVendorEscaped';
                            // UNMASKED_RENDERER_WEBGL (0x9246) / RENDERER (0x1F01)
                            if (param === 0x9246 || param === 0x1F01) return '$webglRendererEscaped';
                            return origGetParameter.apply(this, arguments);
                        };
                    };
                    if (window.WebGLRenderingContext) patchWebGL(WebGLRenderingContext.prototype);
                    if (window.WebGL2RenderingContext) patchWebGL(WebGL2RenderingContext.prototype);
                } catch (_) {}
            })();
        """.trimIndent()
    }

    private fun escapeJs(value: String): String {
        return value
            .replace("\\", "\\\\")
            .replace("'", "\\'")
            .replace("\n", "\\n")
            .replace("\r", "")
    }
}
