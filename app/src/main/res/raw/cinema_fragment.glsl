#version 300 es
#extension GL_OES_EGL_image_external_essl3 : require
precision highp float;

in vec2 vTexCoord;
in vec2 vScreenCoord;

uniform samplerExternalOES uCameraTex;
uniform sampler2D uMaskTex;

uniform vec2 uTexelSize;
uniform float uAspectRatio;
uniform float uTime;

// Pro Color Grading Uniforms
uniform float uHighlights;   // -1.0 to 1.0 (positive = recover/tame blown-out highlights)
uniform float uShadows;      // -1.0 to 1.0 (positive = lift shadows)
uniform float uContrast;     // -1.0 to 1.0
uniform float uSaturation;   // -1.0 to 1.0
uniform float uSharpness;    // 0.0 to 1.0
uniform int uLookPreset;     // 0=Natural Night, 1=Teal&Orange, 2=Warm Studio, 3=Moody Noir

// Virtual Background Studio Lighting Uniforms
uniform int uSegmentationEnabled;
uniform int uMirrorMask;
uniform float uRimIntensity;

uniform int uSpot1Enabled;
uniform vec2 uSpot1Pos;
uniform vec3 uSpot1Color;
uniform float uSpot1Radius;
uniform float uSpot1Intensity;

uniform int uSpot2Enabled;
uniform vec2 uSpot2Pos;
uniform vec3 uSpot2Color;
uniform float uSpot2Radius;
uniform float uSpot2Intensity;

// UI-Only Overexposure Zebra Overlay (ALWAYS 0 during video encoding)
uniform int uZebraEnabled;

out vec4 fragColor;

float getLuma(vec3 c) {
    return dot(c, vec3(0.2126, 0.7152, 0.0722));
}

vec3 applyUnsharpMask(vec3 centerColor) {
    if (uSharpness <= 0.001) {
        return centerColor;
    }
    vec3 n = texture(uCameraTex, vTexCoord + vec2(0.0, uTexelSize.y)).rgb;
    vec3 s = texture(uCameraTex, vTexCoord - vec2(0.0, uTexelSize.y)).rgb;
    vec3 e = texture(uCameraTex, vTexCoord + vec2(uTexelSize.x, 0.0)).rgb;
    vec3 w = texture(uCameraTex, vTexCoord - vec2(uTexelSize.x, 0.0)).rgb;
    vec3 blur = (n + s + e + w) * 0.25;
    vec3 detail = centerColor - blur;
    return clamp(centerColor + detail * (uSharpness * 1.35), 0.0, 1.0);
}

vec3 applyHighlightsAndShadows(vec3 color) {
    float luma = getLuma(color);

    // Highlights Recovery: smooth filmic shoulder compression targeting > 0.58 luma
    float hiWeight = smoothstep(0.48, 0.96, luma);
    if (uHighlights > 0.0) {
        float compress = uHighlights * 0.42 * hiWeight;
        float targetLuma = max(0.0, luma - compress * (luma * 0.85 + 0.15));
        float scale = (luma > 0.001) ? (targetLuma / luma) : 1.0;
        color = mix(color, color * scale, 0.88);
        // Preserve warm skin chroma in compressed highlights instead of turning gray
        color = mix(color, pow(clamp(color, 0.0, 1.0), vec3(1.0 + uHighlights * 0.12)), hiWeight * 0.35);
    } else if (uHighlights < 0.0) {
        color += color * (-uHighlights * 0.28 * hiWeight);
    }

    // Shadows Lift: smooth toe lift targeting < 0.45 luma
    float shWeight = 1.0 - smoothstep(0.05, 0.55, luma);
    if (uShadows > 0.0) {
        color += (1.0 - color) * (uShadows * 0.24 * shWeight);
    } else if (uShadows < 0.0) {
        color *= (1.0 + uShadows * 0.35 * shWeight);
    }

    return clamp(color, 0.0, 1.0);
}

vec3 applyCinemaLook(vec3 color, int preset) {
    float luma = getLuma(color);
    if (preset == 0) {
        // Natural Night: subtle highlight roll-off, clean neutral shadows, natural skin tone
        vec3 shoulder = color / (1.0 + max(vec3(0.0), color - 0.82) * 0.45);
        vec3 warmSkin = mix(shoulder, shoulder * vec3(1.02, 1.00, 0.97), smoothstep(0.25, 0.70, luma) * 0.35);
        return clamp(warmSkin, 0.0, 1.0);
    } else if (preset == 1) {
        // Teal & Orange: cool cyan-teal shadows, warm golden-orange skin & highlights
        vec3 shadowTint = vec3(0.84, 1.02, 1.12);
        vec3 highlightTint = vec3(1.12, 1.02, 0.86);
        vec3 graded = color * mix(shadowTint, highlightTint, smoothstep(0.18, 0.78, luma));
        graded = mix(vec3(getLuma(graded)), graded, 1.12);
        return clamp(graded, 0.0, 1.0);
    } else if (preset == 2) {
        // Warm Studio: luxury champagne golden warmth + soft creamy roll-off
        vec3 warm = color * vec3(1.07, 1.02, 0.91);
        warm = warm + vec3(0.02, 0.012, 0.0) * (1.0 - luma);
        return clamp(warm, 0.0, 1.0);
    } else {
        // Moody Noir: rich deep blacks, silver-blue shadows, high micro-contrast
        vec3 sCurve = smoothstep(0.04, 0.96, color);
        vec3 moody = mix(color, sCurve, 0.42);
        moody *= mix(vec3(0.90, 0.96, 1.06), vec3(1.03, 1.01, 0.98), luma);
        moody = mix(vec3(getLuma(moody)), moody, 0.78);
        return clamp(moody, 0.0, 1.0);
    }
}

vec3 computeSpotlightContribution(vec2 uv, vec2 pos, vec3 lightColor, float radius, float intensity) {
    vec2 diff = uv - pos;
    diff.x *= uAspectRatio;
    float dist = length(diff);
    float r = max(0.08, radius);
    float falloff = exp(-(dist * dist) / (2.0 * r * r * 0.38));
    return lightColor * (falloff * intensity);
}

void main() {
    vec3 color = texture(uCameraTex, vTexCoord).rgb;

    // 1. Sharpness
    color = applyUnsharpMask(color);

    // 2. Highlights Recovery & Shadows Lift
    color = applyHighlightsAndShadows(color);

    // 3. Contrast (S-curve pivot around 0.5)
    float contrastFactor = 1.0 + uContrast * 0.55;
    color = clamp((color - 0.5) * contrastFactor + 0.5, 0.0, 1.0);

    // 4. Saturation
    float satLuma = getLuma(color);
    float satFactor = 1.0 + uSaturation * 0.75;
    color = clamp(mix(vec3(satLuma), color, satFactor), 0.0, 1.0);

    // 5. Cinema Look Preset
    color = applyCinemaLook(color, uLookPreset);

    // 6. Live Virtual Background Studio Spotlights (ML Kit Mask)
    if (uSegmentationEnabled == 1) {
        vec2 maskUv = vScreenCoord;
        if (uMirrorMask == 1) {
            maskUv.x = 1.0 - maskUv.x;
        }
        float fgProb = texture(uMaskTex, maskUv).r;

        // Smooth feathered separation: background gets full virtual lighting, foreground stays clean
        float bgMask = 1.0 - smoothstep(0.28, 0.74, fgProb);
        float rimMask = smoothstep(0.18, 0.52, fgProb) * (1.0 - smoothstep(0.52, 0.84, fgProb));

        vec3 spotLight = vec3(0.0);
        if (uSpot1Enabled == 1) {
            spotLight += computeSpotlightContribution(
                vScreenCoord, uSpot1Pos, uSpot1Color, uSpot1Radius, uSpot1Intensity
            );
        }
        if (uSpot2Enabled == 1) {
            spotLight += computeSpotlightContribution(
                vScreenCoord, uSpot2Pos, uSpot2Color, uSpot2Radius, uSpot2Intensity
            );
        }

        // Screen-blend style lighting on background so dark walls glow cinematically without harsh clipping
        vec3 litBg = 1.0 - (1.0 - color) * (1.0 - clamp(spotLight * 0.85, 0.0, 0.95));
        litBg += spotLight * 0.18;
        color = mix(color, clamp(litBg, 0.0, 1.0), bgMask);

        // Subtle rim-light bleed along hair/shoulders edge
        if (uRimIntensity > 0.001) {
            color = clamp(color + spotLight * (rimMask * uRimIntensity * 0.55), 0.0, 1.0);
        }
    }

    // 7. UI-Only Overexposure Zebra Stripes (never enabled on video encoder surface)
    if (uZebraEnabled == 1) {
        float finalLuma = getLuma(color);
        if (finalLuma > 0.92) {
            float stripe = sin((gl_FragCoord.x + gl_FragCoord.y) * 0.45 - uTime * 7.5);
            if (stripe > 0.0) {
                color = mix(color, vec3(1.0, 0.22, 0.22), 0.72);
            } else {
                color = mix(color, vec3(0.06, 0.06, 0.08), 0.65);
            }
        }
    }

    fragColor = vec4(clamp(color, 0.0, 1.0), 1.0);
}
