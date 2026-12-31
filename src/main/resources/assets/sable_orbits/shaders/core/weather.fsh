#version 150

uniform sampler2D Sampler0;
uniform vec4 ColorModulator;
in vec2 texCoord0;
in vec4 vertexColor;
out vec4 fragColor;

void main() {
    // Interpolate the cube-local position, not UVs. A moving vortex then
    // crosses all twelve edges continuously, including the polar faces.
    float row = floor(texCoord0.y);
    vec3 p = normalize(vertexColor.rgb * 2.0 - 1.0);
    // EarthRotation places the playable north pole on the -X face.
    if (row < 2.0) p = vec3(p.y, -p.x, p.z);
    float longitude = atan(p.x, p.z) / 6.2831853 + 0.5 + texCoord0.x;
    float latitude = acos(clamp(p.y, -1.0, 1.0)) / 3.14159265;
    float light = 2.0 * fract(texCoord0.y);
    vec2 size = vec2(textureSize(Sampler0, 0));
    float height = size.x * 0.5;
    float v = (row * height + 0.5 + latitude * (height - 1.0)) / size.y;
    vec4 cloud = texture(Sampler0, vec2(fract(longitude), v));
    fragColor = vec4(cloud.rgb * light, cloud.a * vertexColor.a) * ColorModulator;
}
