// Run from the repository root with bun tools/sky.mjs after placing these files in build/.
// https://heasarc.gsfc.nasa.gov/FTP/heasarc/dbase/tdat_files/heasarc_bsc5p.tdat.gz
// https://lambda.gsfc.nasa.gov/data/cobe/dirbe/ancil/skyinfo/DIRBE_SKYMAP_INFO.FITS
// https://lambda.gsfc.nasa.gov/data/cobe/dirbe/zsma/DIRBE_BAND1A_ZSMA.FITS
// https://lambda.gsfc.nasa.gov/data/cobe/dirbe/zsma/DIRBE_BAND2A_ZSMA.FITS
import assert from "node:assert/strict";

const resources = "src/main/resources";
const tdat = new TextDecoder().decode(Bun.gunzipSync(await Bun.file("build/heasarc_bsc5p.tdat.gz").bytes()));
const fields = tdat.match(/^line\[1\] = (.+)$/m)[1].split(" ");
const columns = ["hr", "ra", "dec", "vmag", "bv_color"].map(name => fields.indexOf(name));
assert(columns.every(index => index >= 0));
const stars = tdat.split("<DATA>\n")[1].split("<END>")[0].trim().split("\n")
    .map(line => line.split("|"))
    .map(row => columns.map(i => row[i]))
    .filter(row => row[3] !== "") // The 14 non-stellar HR entries lack V magnitudes.
    .sort((a, b) => a[3] - b[3] || a[0] - b[0]);
assert.equal(stars.length, 9096);
await Bun.write(resources + "/data/computercraft/lua/rom/orbits/bsc5.csv",
    "HR,RA_J2000_deg,Dec_J2000_deg,Vmag,B-V\n" + stars.map(row => row.join(",")).join("\n") + "\n");

// COBE/DIRBE resolution 9. Read the binary table after the padded FITS header.
const count = 6 * 256 * 256;
async function table(name, stride) {
    const bytes = Buffer.from(await Bun.file("build/DIRBE_" + name + ".FITS").bytes());
    let offset = bytes.indexOf("XTENSION= 'BINTABLE'");
    assert(offset >= 0);
    while (offset < bytes.length && bytes.toString("ascii", offset, offset + 8) !== "END     ") offset += 80;
    const data = bytes.subarray(Math.ceil((offset + 80) / 2880) * 2880);
    assert(data.length >= count * stride);
    for (let i = 0; i < count; i++) assert.equal(data.readInt32BE(i * stride), i);
    return data;
}
const positions = await table("SKYMAP_INFO", 28);
const short = await table("BAND1A_ZSMA", 17);
const long = await table("BAND2A_ZSMA", 17);

// Smooth the two log intensities over the detector beam, including across cube edges.
// Each face uses CameraFrame.skyColor's coordinates in the game's X,Z,Y ecliptic frame.
const side = 512;
const width = side * 6;
const pixels = new Uint8Array(width * side * 3);
const rad = Math.PI / 180;
for (let face = 0; face < 6; face++) {
    const a = new Float64Array(side * side);
    const b = new Float64Array(side * side);
    const weights = new Float64Array(side * side);
    for (let i = 0; i < count; i++) {
        const lon = positions.readFloatBE(28 * i + 4) * rad;
        const lat = positions.readFloatBE(28 * i + 8) * rad;
        const x = Math.cos(lon) * Math.cos(lat), y = Math.sin(lat), z = Math.sin(lon) * Math.cos(lat);
        const depth = [z, x, -z, -x, y, -y][face];
        if (depth < 0.55) continue;
        const u = [x, -z, -x, z, x, x][face] / depth;
        const v = [-y, -y, -y, -y, z, -z][face] / depth;
        if (Math.max(Math.abs(u), Math.abs(v)) > 1.07) continue;
        const cx = (u + 1) * side / 2 - 0.5, cy = (v + 1) * side / 2 - 0.5;
        const sigma = 0.32 * rad * side / (2 * depth);
        const radius = Math.ceil(3 * sigma / depth);
        const j = Math.log1p(1.7 * Math.max(0, short.readFloatBE(17 * i + 4) - 0.12));
        const k = Math.log1p(1.5 * Math.max(0, long.readFloatBE(17 * i + 4) - 0.1));
        for (let py = Math.max(0, Math.ceil(cy - radius)); py <= Math.min(side - 1, cy + radius); py++) {
            for (let px = Math.max(0, Math.ceil(cx - radius)); px <= Math.min(side - 1, cx + radius); px++) {
                const dx = px - cx, dy = py - cy;
                const radial = depth * (dx * u + dy * v);
                const weight = Math.exp(-(dx * dx + dy * dy - radial * radial) / (2 * sigma * sigma));
                const p = py * side + px;
                a[p] += j * weight;
                b[p] += k * weight;
                weights[p] += weight;
            }
        }
    }
    for (let p = 0; p < weights.length; p++) {
        assert(weights[p] > 0);
        a[p] /= weights[p];
        b[p] /= weights[p];
    }
    // Avoid counting individual bright stars a second time in the diffuse map.
    // Estimate the local sky from the median of a ring outside the DIRBE beam.
    const ring = new Float64Array(8);
    function diffuse(values, p) {
        const x = p % side, y = Math.floor(p / side);
        const radius = Math.min(6, x, y, side - 1 - x, side - 1 - y);
        let i = 0;
        for (let dy = -1; dy <= 1; dy++) {
            for (let dx = -1; dx <= 1; dx++) {
                if (dx || dy) ring[i++] = values[p + radius * (dy * side + dx)];
            }
        }
        ring.sort();
        return Math.min(values[p], (ring[3] + ring[4]) / 2 + .06);
    }
    for (let p = 0; p < weights.length; p++) {
        const j = diffuse(a, p), k = diffuse(b, p);
        const out = (Math.floor(p / side) * width + face * side + p % side) * 3;
        // False colour. Keep the diffuse background well below guide-star peaks.
        pixels[out] = Math.round(2 + 9 * k + 2 * j);
        pixels[out + 1] = Math.round(3 + 7 * j + 2 * k);
        pixels[out + 2] = Math.round(8 + 15 * j + 2 * k);
    }
}
const encoded = Bun.spawnSync(["ffmpeg", "-v", "error", "-f", "rawvideo", "-pixel_format", "rgb24",
    "-video_size", width + "x" + side, "-i", "pipe:0", "-frames:v", "1", "-compression_level", "9",
    "-y", resources + "/assets/sable_orbits/textures/space/milky_way.png"], {stdin: pixels, stderr: "inherit"});
assert.equal(encoded.exitCode, 0);
