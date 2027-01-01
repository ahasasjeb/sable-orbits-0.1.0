#version 150

uniform sampler2D Sampler0;
uniform vec4 ColorModulator;
uniform vec4 CloudFlash; // body-fixed cube coordinates and local pulse amplitude
uniform float FlashInvRadius2;
in vec2 texCoord0;
in vec4 vertexColor;
out vec4 fragColor;

void main() {
    // Interpolate the cube-local position, not UVs. A moving vortex then
    // crosses all twelve edges continuously, including the polar faces.
    float row = floor(texCoord0.y);
    vec3 local = vertexColor.rgb * 2.0 - 1.0;
    vec3 p = normalize(local);
    float longitude = atan(p.x, p.z) / 6.2831853 + 0.5 + texCoord0.x;
    float latitude = acos(clamp(p.y, -1.0, 1.0)) / 3.14159265;
    float light = 2.0 * fract(texCoord0.y);
    vec2 size = vec2(textureSize(Sampler0, 0));
    float height = size.x * 0.5;
    float v = (row * height + 0.5 + latitude * (height - 1.0)) / size.y;
    vec4 cloud = texture(Sampler0, vec2(fract(longitude), v));
    // Blend in the tiled turbulence only when the global weather field
    // is magnified. The oblique projection stays continuous across edges.
    float detail = 1.0 - smoothstep(0.001, 0.008, length(fwidth(local)));
    if (detail > 0.0) {
        vec2 uv = vec2(local.x + 0.74 * local.z, local.y - 0.65 * local.z);
        uv = fract(uv * vec2(3.0, 6.0) + texCoord0.x * vec2(14.0, -5.0));
        uv.y = 1.0 - (0.5 + uv.y * (height - 1.0)) / size.y;
        float density = texture(Sampler0, uv).r - 0.5;
        cloud.rgb *= 1.0 + 0.55 * density * detail;
        if (vertexColor.a < 1.0) cloud.a = clamp(cloud.a + density * detail * 0.7, 0.0, 1.0);
    }
    vec3 base = cloud.rgb * light;
    if (CloudFlash.w > 0.0) {
        vec3 dist = local - CloudFlash.xyz;
        float weight = max(0.0, 1.0 - dot(dist, dist) * FlashInvRadius2);
        base = mix(base, vec3(220.0, 231.0, 255.0) / 255.0, CloudFlash.w * weight * weight);
    }
    fragColor = vec4(base, cloud.a * vertexColor.a) * ColorModulator;
}
