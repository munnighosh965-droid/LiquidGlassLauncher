package de.markusfisch.android.pielauncher.graphics;

public final class LiquidGlassShaders {
	private LiquidGlassShaders() {
	}

	public static final String GLOW_AGSL =
			"uniform float2 uResolution;\n" +
			"uniform float uTime;\n" +
			"uniform float uDim;\n" +
			"half4 main(float2 fragCoord) {\n" +
			"	float2 res = max(uResolution, float2(1.0, 1.0));\n" +
			"	float2 uv = fragCoord / res;\n" +
			"	float aspect = res.x / res.y;\n" +
			"	float2 p = float2((uv.x - 0.5) * aspect, uv.y - 0.5);\n" +
			"	float t = uTime * 0.35;\n" +
			"	float2 c1 = float2(sin(t * 0.71) * 0.36 * aspect, cos(t * 0.53) * 0.34);\n" +
			"	float2 c2 = float2(cos(t * 0.47 + 2.1) * 0.40 * aspect, sin(t * 0.67 + 1.3) * 0.36);\n" +
			"	float2 c3 = float2(sin(t * 0.39 + 4.2) * 0.34 * aspect, cos(t * 0.59 + 3.4) * 0.38);\n" +
			"	float2 c4 = float2(cos(t * 0.61 + 5.0) * 0.30 * aspect, sin(t * 0.43 + 4.8) * 0.30);\n" +
			"	float d1 = length(p - c1);\n" +
			"	float d2 = length(p - c2);\n" +
			"	float d3 = length(p - c3);\n" +
			"	float d4 = length(p - c4);\n" +
			"	float w1 = exp(-d1 * d1 * 2.6);\n" +
			"	float w2 = exp(-d2 * d2 * 2.4);\n" +
			"	float w3 = exp(-d3 * d3 * 2.8);\n" +
			"	float w4 = exp(-d4 * d4 * 3.1);\n" +
			"	float3 col = float3(0.045, 0.065, 0.125);\n" +
			"	col += float3(0.14, 0.42, 0.98) * w1 * 0.88;\n" +
			"	col += float3(0.04, 0.78, 0.86) * w2 * 0.78;\n" +
			"	col += float3(0.62, 0.24, 0.92) * w3 * 0.76;\n" +
			"	col += float3(0.95, 0.40, 0.52) * w4 * 0.62;\n" +
			"	float wave = 0.5 + 0.5 * sin(p.x * 2.6 - p.y * 2.1 + t * 0.8);\n" +
			"	col += float3(0.05, 0.08, 0.14) * wave * 0.45;\n" +
			"	col = clamp(col, 0.0, 1.0) * clamp(1.0 - uDim, 0.0, 1.0);\n" +
			"	return half4(half3(col), 1.0);\n" +
			"}\n";

	public static final String LIQUID_GLASS_AGSL =
			"uniform shader uContent;\n" +
			"uniform float2 uResolution;\n" +
			"uniform float2 uPointer;\n" +
			"uniform float uRimWidth;\n" +
			"uniform float uBend;\n" +
			"uniform float uDispersion;\n" +
			"uniform float uZoom;\n" +
			"uniform float uHighlight;\n" +
			"uniform float uDensity;\n" +
			"uniform int uCount;\n" +
			"uniform int uOpaqueBackdrop;\n" +
			"uniform float uRx[12];\n" +
			"uniform float uRy[12];\n" +
			"uniform float uRw[12];\n" +
			"uniform float uRh[12];\n" +
			"uniform float uRr[12];\n" +
			"uniform float uAlpha[12];\n" +
			"float sdShape(float2 p, float2 center, float2 halfSize, float r) {\n" +
			"	if (r < 0.0) {\n" +
			"		float halfThick = -r;\n" +
			"		float ringRad = max(min(halfSize.x, halfSize.y) - halfThick, 1.0);\n" +
			"		return abs(length(p - center) - ringRad) - halfThick;\n" +
			"	}\n" +
			"	float cr = clamp(r, 0.0, min(halfSize.x, halfSize.y));\n" +
			"	float2 q = abs(p - center) - (halfSize - cr);\n" +
			"	return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - cr;\n" +
			"}\n" +
			"float2 clampPos(float2 pos, float2 res) {\n" +
			"	return clamp(pos, float2(0.5, 0.5), max(res - float2(0.5, 0.5), float2(0.5, 0.5)));\n" +
			"}\n" +
			"float3 sampleUnpremul(float2 pos, out float alpha) {\n" +
			"	half4 s = uContent.eval(pos);\n" +
			"	alpha = clamp(float(s.a), 0.0, 1.0);\n" +
			"	if (alpha > 0.001) {\n" +
			"		return clamp(float3(s.rgb) / alpha, 0.0, 1.0);\n" +
			"	}\n" +
			"	return float3(0.0);\n" +
			"}\n" +
			"half4 main(float2 fragCoord) {\n" +
			"	half4 raw = uContent.eval(fragCoord);\n" +
			"	if (uCount <= 0) {\n" +
			"		return raw;\n" +
			"	}\n" +
			"	float minDist = 1e6;\n" +
			"	float minShadowDist = 1e6;\n" +
			"	float2 bestCenter = float2(0.0);\n" +
			"	float2 bestHalf = float2(1.0);\n" +
			"	float bestRadius = 0.0;\n" +
			"	float bestAlpha = 0.0;\n" +
			"	float shadowAlphaMax = 0.0;\n" +
			"	float shadowOffsetY = 6.0 * uDensity;\n" +
			"	float2 shadowP = fragCoord - float2(0.0, shadowOffsetY);\n" +
			"	for (int i = 0; i < 12; ++i) {\n" +
			"		if (i < uCount && uRw[i] > 0.5 && uRh[i] > 0.5 && uAlpha[i] > 0.01) {\n" +
			"			float2 halfSize = float2(uRw[i] * 0.5, uRh[i] * 0.5);\n" +
			"			float2 center = float2(uRx[i], uRy[i]) + halfSize;\n" +
			"			float r = uRr[i];\n" +
			"			float d = sdShape(fragCoord, center, halfSize, r);\n" +
			"			if (d < minDist) {\n" +
			"				minDist = d;\n" +
			"				bestCenter = center;\n" +
			"				bestHalf = halfSize;\n" +
			"				bestRadius = r;\n" +
			"				bestAlpha = uAlpha[i];\n" +
			"			}\n" +
			"			float sd = sdShape(shadowP, center, halfSize, r);\n" +
			"			if (sd < minShadowDist) {\n" +
			"				minShadowDist = sd;\n" +
			"				shadowAlphaMax = max(shadowAlphaMax, uAlpha[i]);\n" +
			"			}\n" +
			"		}\n" +
			"	}\n" +
			"	float shadowBlur = 16.0 * uDensity;\n" +
			"	if (minDist > 1.5 && minShadowDist > shadowBlur) {\n" +
			"		return raw;\n" +
			"	}\n" +
			"	float baseAlpha = clamp(float(raw.a), 0.0, 1.0);\n" +
			"	float shadowFactor = (1.0 - smoothstep(-2.0 * uDensity, shadowBlur, minShadowDist)) * 0.28 * shadowAlphaMax;\n" +
			"	float3 outPremul = float3(raw.rgb) * (1.0 - shadowFactor);\n" +
			"	float outAlpha = uOpaqueBackdrop != 0 ? 1.0 : clamp(baseAlpha + shadowFactor * (1.0 - baseAlpha), 0.0, 1.0);\n" +
			"	if (minDist < 0.5) {\n" +
			"		float distInside = max(-minDist, 0.0);\n" +
			"		float rim = max(uRimWidth, 1.0);\n" +
			"		float effRim = bestRadius < 0.0 ? min(rim, max(-bestRadius, 1.0)) : rim;\n" +
			"		float t = clamp(distInside / effRim, 0.0, 1.0);\n" +
			"		float omt = 1.0 - t;\n" +
			"		float m = 1.0 - sqrt(clamp(1.0 - omt * omt, 0.0, 1.0));\n" +
			"		float cornerRound = bestRadius < 0.0\n" +
			"			? bestRadius\n" +
			"			: min(bestRadius + max(effRim * 0.32, 6.0 * uDensity), min(bestHalf.x, bestHalf.y));\n" +
			"		float eps = max(1.5 * uDensity, 1.5);\n" +
			"		float dx = sdShape(fragCoord + float2(eps, 0.0), bestCenter, bestHalf, cornerRound)\n" +
			"			- sdShape(fragCoord - float2(eps, 0.0), bestCenter, bestHalf, cornerRound);\n" +
			"		float dy = sdShape(fragCoord + float2(0.0, eps), bestCenter, bestHalf, cornerRound)\n" +
			"			- sdShape(fragCoord - float2(0.0, eps), bestCenter, bestHalf, cornerRound);\n" +
			"		float2 grad = float2(dx, dy);\n" +
			"		float gLen = length(grad);\n" +
			"		float2 n = gLen > 0.0001 ? grad / gLen : float2(0.0, -1.0);\n" +
			"		float2 lensCenter = bestCenter;\n" +
			"		if (bestRadius < 0.0) {\n" +
			"			float2 rel = fragCoord - bestCenter;\n" +
			"			float rLen = length(rel);\n" +
			"			float ringRad = max(min(bestHalf.x, bestHalf.y) - (-bestRadius), 1.0);\n" +
			"			lensCenter = bestCenter + (rLen > 0.001 ? rel / rLen : float2(1.0, 0.0)) * ringRad;\n" +
			"		}\n" +
			"		float2 localPos = fragCoord - lensCenter;\n" +
			"		float2 baseSample = lensCenter + localPos / max(uZoom, 0.5);\n" +
			"		float2 refrOffset = -n * (m * effRim * uBend);\n" +
			"		float2 posR = clampPos(baseSample + refrOffset * (1.0 - uDispersion), uResolution);\n" +
			"		float2 posG = clampPos(baseSample + refrOffset, uResolution);\n" +
			"		float2 posB = clampPos(baseSample + refrOffset * (1.0 + uDispersion), uResolution);\n" +
			"		float aR;\n" +
			"		float aG;\n" +
			"		float aB;\n" +
			"		float3 sR = sampleUnpremul(posR, aR);\n" +
			"		float3 sG = sampleUnpremul(posG, aG);\n" +
			"		float3 sB = sampleUnpremul(posB, aB);\n" +
			"		sR -= max(sR - float3(0.58), float3(0.0)) * 0.7;\n" +
			"		sG -= max(sG - float3(0.58), float3(0.0)) * 0.7;\n" +
			"		sB -= max(sB - float3(0.58), float3(0.0)) * 0.7;\n" +
			"		float2 toLight = uPointer - fragCoord;\n" +
			"		float lightLen = length(toLight);\n" +
			"		float2 lightDir = lightLen > 1.0 ? toLight / lightLen : float2(-0.5, -0.866);\n" +
			"		float ndl = max(dot(n, lightDir), 0.0);\n" +
			"		float ndl2 = ndl * ndl;\n" +
			"		float facing = ndl2 * ndl2 * ndl;\n" +
			"		float opp = max(dot(n, -lightDir), 0.0);\n" +
			"		float opp2 = opp * opp;\n" +
			"		float opposite = opp2 * opp2 * opp * 0.32;\n" +
			"		float rimEdge = 1.0 - smoothstep(0.0, max(2.2 * uDensity, 2.0), distInside);\n" +
			"		float rimSheen = m * m * 0.22;\n" +
			"		float fresnel = (1.0 - smoothstep(0.0, max(1.3 * uDensity, 1.3), distInside)) * 0.14;\n" +
			"		float spec = ((rimEdge * 0.85 + rimSheen) * (facing + opposite) + fresnel) * uHighlight;\n" +
			"		float aa = (1.0 - smoothstep(-0.5, 0.5, minDist)) * bestAlpha;\n" +
			"		if (uOpaqueBackdrop != 0) {\n" +
			"			float3 col = float3(sR.r, sG.g, sB.b);\n" +
			"			col = mix(col, float3(0.95, 0.97, 1.0), 0.04);\n" +
			"			col = clamp(col + float3(spec), 0.0, 1.0);\n" +
			"			outPremul = mix(outPremul, col, aa);\n" +
			"			outAlpha = 1.0;\n" +
			"		} else {\n" +
			"			float glassBody = 0.08;\n" +
			"			float3 glassTint = float3(0.92, 0.96, 1.0);\n" +
			"			float pR = sR.r * aR + glassTint.r * glassBody * (1.0 - aR);\n" +
			"			float pG = sG.g * aG + glassTint.g * glassBody * (1.0 - aG);\n" +
			"			float pB = sB.b * aB + glassTint.b * glassBody * (1.0 - aB);\n" +
			"			float refrAlpha = clamp(max(aR, max(aG, aB)), 0.0, 1.0);\n" +
			"			float glassAlpha = clamp(max(glassBody, refrAlpha) + spec * 0.75, 0.0, 1.0);\n" +
			"			float3 glassPremul = clamp(float3(pR, pG, pB) + float3(spec * 0.9), 0.0, 1.0);\n" +
			"			outPremul = mix(outPremul, glassPremul, aa);\n" +
			"			outAlpha = mix(outAlpha, glassAlpha, aa);\n" +
			"		}\n" +
			"	}\n" +
			"	return half4(half3(outPremul), half(outAlpha));\n" +
			"}\n";

	public static final String GLES2_VERTEX =
			"attribute vec2 aPos;\n" +
			"varying vec2 vUv;\n" +
			"void main() {\n" +
			"	vUv = aPos * 0.5 + 0.5;\n" +
			"	gl_Position = vec4(aPos, 0.0, 1.0);\n" +
			"}\n";

	public static final String GLES2_FRAGMENT =
			"precision highp float;\n" +
			"varying vec2 vUv;\n" +
			"uniform sampler2D uImageTex;\n" +
			"uniform vec2 uResolution;\n" +
			"uniform vec2 uPointer;\n" +
			"uniform vec4 uCoverRect;\n" +
			"uniform float uTime;\n" +
			"uniform float uDim;\n" +
			"uniform float uRimWidth;\n" +
			"uniform float uBend;\n" +
			"uniform float uDispersion;\n" +
			"uniform float uZoom;\n" +
			"uniform float uHighlight;\n" +
			"uniform float uDensity;\n" +
			"uniform int uUseImage;\n" +
			"uniform int uCount;\n" +
			"uniform float uRx[12];\n" +
			"uniform float uRy[12];\n" +
			"uniform float uRw[12];\n" +
			"uniform float uRh[12];\n" +
			"uniform float uRr[12];\n" +
			"uniform float uAlpha[12];\n" +
			"vec3 evalGlow(vec2 pPx) {\n" +
			"	vec2 uv = pPx / max(uResolution, vec2(1.0));\n" +
			"	float aspect = uResolution.x / max(uResolution.y, 1.0);\n" +
			"	vec2 p = vec2((uv.x - 0.5) * aspect, uv.y - 0.5);\n" +
			"	float t = uTime * 0.35;\n" +
			"	vec2 c1 = vec2(sin(t * 0.71) * 0.36 * aspect, cos(t * 0.53) * 0.34);\n" +
			"	vec2 c2 = vec2(cos(t * 0.47 + 2.1) * 0.40 * aspect, sin(t * 0.67 + 1.3) * 0.36);\n" +
			"	vec2 c3 = vec2(sin(t * 0.39 + 4.2) * 0.34 * aspect, cos(t * 0.59 + 3.4) * 0.38);\n" +
			"	vec2 c4 = vec2(cos(t * 0.61 + 5.0) * 0.30 * aspect, sin(t * 0.43 + 4.8) * 0.30);\n" +
			"	float d1 = length(p - c1);\n" +
			"	float d2 = length(p - c2);\n" +
			"	float d3 = length(p - c3);\n" +
			"	float d4 = length(p - c4);\n" +
			"	vec3 col = vec3(0.045, 0.065, 0.125);\n" +
			"	col += vec3(0.14, 0.42, 0.98) * exp(-d1 * d1 * 2.6) * 0.88;\n" +
			"	col += vec3(0.04, 0.78, 0.86) * exp(-d2 * d2 * 2.4) * 0.78;\n" +
			"	col += vec3(0.62, 0.24, 0.92) * exp(-d3 * d3 * 2.8) * 0.76;\n" +
			"	col += vec3(0.95, 0.40, 0.52) * exp(-d4 * d4 * 3.1) * 0.62;\n" +
			"	float wave = 0.5 + 0.5 * sin(p.x * 2.6 - p.y * 2.1 + t * 0.8);\n" +
			"	col += vec3(0.05, 0.08, 0.14) * wave * 0.45;\n" +
			"	return clamp(col, 0.0, 1.0) * clamp(1.0 - uDim, 0.0, 1.0);\n" +
			"}\n" +
			"vec3 evalBg(vec2 pPx) {\n" +
			"	if (uUseImage != 0) {\n" +
			"		vec2 uv = clamp(pPx / max(uResolution, vec2(1.0)), vec2(0.0), vec2(1.0));\n" +
			"		vec2 imgUv = clamp(uCoverRect.xy + uv * uCoverRect.zw, vec2(0.001), vec2(0.999));\n" +
			"		return texture2D(uImageTex, imgUv).rgb * clamp(1.0 - uDim, 0.0, 1.0);\n" +
			"	}\n" +
			"	return evalGlow(pPx);\n" +
			"}\n" +
			"float sdShape(vec2 p, vec2 center, vec2 halfSize, float r) {\n" +
			"	if (r < 0.0) {\n" +
			"		float halfThick = -r;\n" +
			"		float ringRad = max(min(halfSize.x, halfSize.y) - halfThick, 1.0);\n" +
			"		return abs(length(p - center) - ringRad) - halfThick;\n" +
			"	}\n" +
			"	float cr = clamp(r, 0.0, min(halfSize.x, halfSize.y));\n" +
			"	vec2 q = abs(p - center) - (halfSize - cr);\n" +
			"	return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - cr;\n" +
			"}\n" +
			"vec2 clampPos(vec2 pos) {\n" +
			"	return clamp(pos, vec2(0.5), max(uResolution - vec2(0.5), vec2(0.5)));\n" +
			"}\n" +
			"void main() {\n" +
			"	vec2 fragCoord = vec2(vUv.x * uResolution.x, (1.0 - vUv.y) * uResolution.y);\n" +
			"	vec3 outRgb = evalBg(fragCoord);\n" +
			"	if (uCount <= 0) {\n" +
			"		gl_FragColor = vec4(outRgb, 1.0);\n" +
			"		return;\n" +
			"	}\n" +
			"	float minDist = 1e6;\n" +
			"	float minShadowDist = 1e6;\n" +
			"	vec2 bestCenter = vec2(0.0);\n" +
			"	vec2 bestHalf = vec2(1.0);\n" +
			"	float bestRadius = 0.0;\n" +
			"	float bestAlpha = 0.0;\n" +
			"	float shadowAlphaMax = 0.0;\n" +
			"	float shadowOffsetY = 6.0 * uDensity;\n" +
			"	vec2 shadowP = fragCoord - vec2(0.0, shadowOffsetY);\n" +
			"	for (int i = 0; i < 12; ++i) {\n" +
			"		if (i < uCount && uRw[i] > 0.5 && uRh[i] > 0.5 && uAlpha[i] > 0.01) {\n" +
			"			vec2 halfSize = vec2(uRw[i] * 0.5, uRh[i] * 0.5);\n" +
			"			vec2 center = vec2(uRx[i], uRy[i]) + halfSize;\n" +
			"			float r = uRr[i];\n" +
			"			float d = sdShape(fragCoord, center, halfSize, r);\n" +
			"			if (d < minDist) {\n" +
			"				minDist = d;\n" +
			"				bestCenter = center;\n" +
			"				bestHalf = halfSize;\n" +
			"				bestRadius = r;\n" +
			"				bestAlpha = uAlpha[i];\n" +
			"			}\n" +
			"			float sd = sdShape(shadowP, center, halfSize, r);\n" +
			"			if (sd < minShadowDist) {\n" +
			"				minShadowDist = sd;\n" +
			"				shadowAlphaMax = max(shadowAlphaMax, uAlpha[i]);\n" +
			"			}\n" +
			"		}\n" +
			"	}\n" +
			"	float shadowBlur = 16.0 * uDensity;\n" +
			"	if (minDist > 1.5 && minShadowDist > shadowBlur) {\n" +
			"		gl_FragColor = vec4(outRgb, 1.0);\n" +
			"		return;\n" +
			"	}\n" +
			"	float shadowFactor = (1.0 - smoothstep(-2.0 * uDensity, shadowBlur, minShadowDist)) * 0.28 * shadowAlphaMax;\n" +
			"	outRgb *= (1.0 - shadowFactor);\n" +
			"	if (minDist < 0.5) {\n" +
			"		float distInside = max(-minDist, 0.0);\n" +
			"		float rim = max(uRimWidth, 1.0);\n" +
			"		float effRim = bestRadius < 0.0 ? min(rim, max(-bestRadius, 1.0)) : rim;\n" +
			"		float t = clamp(distInside / effRim, 0.0, 1.0);\n" +
			"		float omt = 1.0 - t;\n" +
			"		float m = 1.0 - sqrt(clamp(1.0 - omt * omt, 0.0, 1.0));\n" +
			"		float cornerRound = bestRadius < 0.0\n" +
			"			? bestRadius\n" +
			"			: min(bestRadius + max(effRim * 0.32, 6.0 * uDensity), min(bestHalf.x, bestHalf.y));\n" +
			"		float eps = max(1.5 * uDensity, 1.5);\n" +
			"		float dx = sdShape(fragCoord + vec2(eps, 0.0), bestCenter, bestHalf, cornerRound)\n" +
			"			- sdShape(fragCoord - vec2(eps, 0.0), bestCenter, bestHalf, cornerRound);\n" +
			"		float dy = sdShape(fragCoord + vec2(0.0, eps), bestCenter, bestHalf, cornerRound)\n" +
			"			- sdShape(fragCoord - vec2(0.0, eps), bestCenter, bestHalf, cornerRound);\n" +
			"		vec2 grad = vec2(dx, dy);\n" +
			"		float gLen = length(grad);\n" +
			"		vec2 n = gLen > 0.0001 ? grad / gLen : vec2(0.0, -1.0);\n" +
			"		vec2 lensCenter = bestCenter;\n" +
			"		if (bestRadius < 0.0) {\n" +
			"			vec2 rel = fragCoord - bestCenter;\n" +
			"			float rLen = length(rel);\n" +
			"			float ringRad = max(min(bestHalf.x, bestHalf.y) - (-bestRadius), 1.0);\n" +
			"			lensCenter = bestCenter + (rLen > 0.001 ? rel / rLen : vec2(1.0, 0.0)) * ringRad;\n" +
			"		}\n" +
			"		vec2 localPos = fragCoord - lensCenter;\n" +
			"		vec2 baseSample = lensCenter + localPos / max(uZoom, 0.5);\n" +
			"		vec2 refrOffset = -n * (m * effRim * uBend);\n" +
			"		float r = evalBg(clampPos(baseSample + refrOffset * (1.0 - uDispersion))).r;\n" +
			"		float g = evalBg(clampPos(baseSample + refrOffset)).g;\n" +
			"		float b = evalBg(clampPos(baseSample + refrOffset * (1.0 + uDispersion))).b;\n" +
			"		vec3 col = vec3(r, g, b);\n" +
			"		col -= max(col - vec3(0.58), vec3(0.0)) * 0.7;\n" +
			"		col = mix(col, vec3(0.95, 0.97, 1.0), 0.04);\n" +
			"		vec2 toLight = uPointer - fragCoord;\n" +
			"		float lightLen = length(toLight);\n" +
			"		vec2 lightDir = lightLen > 1.0 ? toLight / lightLen : vec2(-0.5, -0.866);\n" +
			"		float ndl = max(dot(n, lightDir), 0.0);\n" +
			"		float ndl2 = ndl * ndl;\n" +
			"		float facing = ndl2 * ndl2 * ndl;\n" +
			"		float opp = max(dot(n, -lightDir), 0.0);\n" +
			"		float opp2 = opp * opp;\n" +
			"		float opposite = opp2 * opp2 * opp * 0.32;\n" +
			"		float rimEdge = 1.0 - smoothstep(0.0, max(2.2 * uDensity, 2.0), distInside);\n" +
			"		float rimSheen = m * m * 0.22;\n" +
			"		float fresnel = (1.0 - smoothstep(0.0, max(1.3 * uDensity, 1.3), distInside)) * 0.14;\n" +
			"		float spec = ((rimEdge * 0.85 + rimSheen) * (facing + opposite) + fresnel) * uHighlight;\n" +
			"		col = clamp(col + vec3(spec), 0.0, 1.0);\n" +
			"		float aa = (1.0 - smoothstep(-0.5, 0.5, minDist)) * bestAlpha;\n" +
			"		outRgb = mix(outRgb, col, aa);\n" +
			"	}\n" +
			"	gl_FragColor = vec4(outRgb, 1.0);\n" +
			"}\n";
}
