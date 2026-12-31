// Bake the longitude/latitude fields sampled by the game and software cameras.
// Run from the project root with bun tools/weather.mjs and ffmpeg on PATH.
import assert from "node:assert/strict";
import { mkdirSync } from "node:fs";

const {abs, cos, exp, floor, hypot, PI, sin} = Math;
const clamp = x => Math.min(1, Math.max(0, x));
const smooth = x => x * x * (3 - 2 * x);
const lerp = (a, b, t) => a + (b - a) * t;
const mix = (a, b, t) => a.map((v, i) => lerp(v, b[i], clamp(t)));
const shade = (rgb, k) => rgb.map(c => c * k);
const tau = 2 * PI;

// Periodic value noise. The longitude seam and the edges of a plasma block
// are both wrapped before interpolation.
let seed = 1729;
const random = Float32Array.from({length: 512 * 512}, () => {
    seed = (Math.imul(1664525, seed) + 1013904223) >>> 0;
    return seed / 2147483648 - 1;
});
function lattice(x, y) {
    return random[(x + 1543 * y) & (random.length - 1)];
}
function noise(u, v, w, h) {
    const x = u * w, y = v * h;
    const a = floor(x), b = floor(y);
    const dx = smooth(x - a), dy = smooth(y - b);
    const i = (a % w + w) % w, j = (b % h + h) % h;
    const k = (i + 1) % w, m = (j + 1) % h;
    return lerp(lerp(lattice(i, j), lattice(k, j), dx),
                lerp(lattice(i, m), lattice(k, m), dx), dy);
}

function field(u, v, w, h) {
    let value = 0, weight = .56;
    for (let octave = 0; octave < 5; octave++) {
        value += weight * noise(u, v, w, h);
        w *= 2;
        h *= 2;
        weight *= .54;
    }
    return value;
}

// Twist a local patch of the flow around an elliptical storm centre.
function vortex(u, v, x, y, width, height, strength) {
    const dx = (u - x) / width, dy = (v - y) / height;
    const r = hypot(dx, dy);
    const angle = strength * exp(-r*r);
    return [x + width * (cos(angle)*dx - sin(angle)*dy),
            y + height * (sin(angle)*dx + cos(angle)*dy), r];
}

function weather(row, u, v) {
    if (row === 13) {
        // Small-scale turbulence for flights through a cloud. Both
        // directions wrap, so it can also advect with the wind.
        const curl = field(u, v, 9, 5);
        const billows = field(u + .045*curl, v - .09*curl, 34, 17);
        const detail = field(u + .014*billows, v + .016*curl, 110, 55);
        const density = 255 * clamp(.5 + .45*curl + .57*billows + .38*detail);
        return [density, density, density, 255];
    }
    const lat = (.5 - v) * PI;
    const polar = smooth(clamp(2 * cos(lat)));
    let storm = 10;
    if (row === 0 || row === 1) {
        [u, v] = vortex(u, v, .29, .29, .058, .09, 4.8);
        [u, v] = vortex(u, v, .73, .69, .065, .104, -4);
    }
    if (row === 5) [u, v, storm] = vortex(u, v, .54, .62, .048, .052, 5.5);
    if (row === 8) [u, v, storm] = vortex(u, v, .36, .61, .048, .043, -4);
    // At the poles all longitudes converge. Fade into a planar field on
    // each cap instead of stretching a full row around a single texel.
    const x = .5 + .5 * cos(lat) * cos(tau * u);
    const z = .5 + .5 * cos(lat) * sin(tau * u);
    const swirl = lerp(field(x, z, 6, 6), field(u, v, 10, 8), polar);
    const eddies = lerp(field(x, z, 24, 24), field(u + .045 * swirl, v - .078 * swirl, 36, 30), polar);
    const fine = lerp(field(x, z, 56, 56), field(u + .01 * eddies, v + .015 * eddies, 90, 64), polar);
    const belt = lat + .048 * swirl + .023 * eddies + .009 * fine;
    const streak = field(u + .02 * eddies, belt / PI, 16, 108) * polar;
    const turbulence = .6 * eddies + .4 * fine;
    let rgb, alpha = 1;
    switch (row) {
        case 0: // Frontal cloud systems with clear gaps and equatorial convection.
            alpha = smooth(clamp(.21 + 1.45 * swirl + turbulence + .42 * streak + .1 * cos(lat * 9)));
            rgb = mix([156,181,207], [255,253,250], alpha + .26 * fine);
            break;
        case 1:
            rgb = [231,244,255];
            alpha = clamp(.1 + 1.3 * streak + .4 * eddies);
            break;
        case 2:
            rgb = mix([185,119,61], [255,249,198], .68 + .17 * sin(13*belt + 4*swirl) + .48 * turbulence);
            break;
        case 3:
            rgb = mix([231,153,102], [254,231,214], abs(lat));
            alpha = clamp(-.2 + 1.6 * swirl + .5 * eddies + .36 * abs(lat));
            break;
        case 4:
            rgb = mix([154,82,33], [255,191,93], .69 + .23*cos(3*belt) + .26 * swirl + .12 * streak);
            break;
        case 5: {
            const band = .53 + .29*cos(19*belt) + .14*sin(39*belt) + .08*cos(62*belt);
            rgb = mix([135,64,41], [255,235,196], band + .28 * streak + .25 * turbulence);
            const r = storm + .13 * eddies + .055 * fine;
            const spot = mix([170,51,30], [255,162,102], .32 + .33*sin(r*15 + eddies) + .55*turbulence);
            rgb = mix(rgb, [255,231,191], smooth(clamp((1.28 - r)*5)));
            rgb = mix(rgb, spot, smooth(clamp((1.04 - r)*8)));
            break;
        }
        case 6: {
            const band = .7 + .12*cos(11*belt) + .09*cos(29*belt) + .07*sin(51*belt);
            rgb = mix([137,96,52], [255,238,183], band + .22*streak + .1*turbulence - .28*abs(lat));
            const hexagon = v * (1 + .065 * cos(6 * tau * u)) + .006 * eddies;
            rgb = mix(rgb, [87,123,123], clamp((.09 - hexagon)*60));
            rgb = mix(rgb, [52,69,76], clamp((.025 - v)*80));
            break;
        }
        case 7:
            rgb = mix([80,169,187], [207,244,232], .33 + .04*sin(belt*20) + .08*streak + .08*turbulence
                + .46*smooth(clamp((abs(belt)-.65)*1.6)));
            break;
        case 8:
            rgb = mix([35,76,168], [85,169,219], .54 + .16*sin(belt*16) + .44*streak + .21*turbulence);
            rgb = mix(rgb, [23,57,119], clamp((1 - storm + .17*eddies)*3));
            rgb = mix(rgb, [206,239,255], clamp((streak + .35*turbulence - .46)*4));
            break;
        case 9: // High, wind-sheared condensates above the main deck.
            rgb = [255,251,232];
            alpha = clamp((streak + .36*turbulence - .12)*1.8);
            break;
        case 10: // Sulfide deck of Jupiter and Saturn.
            rgb = mix([102,56,51], [236,166,98], .53 + .35*streak + .44*turbulence + .18*sin(15*belt));
            break;
        case 11: // Sulfides below methane clouds on the ice giants.
            rgb = mix([27,51,94], [104,169,184], .45 + .45*swirl + .35*turbulence + .33*streak);
            break;
        case 12: // Deep water clouds.
            rgb = mix([39,49,66], [189,196,208], .49 + .39*swirl + .6*turbulence);
            break;
    }
    return [...rgb, 255*alpha];
}

function bake(path, width, height, sample) {
    const pixels = new Uint8ClampedArray(width * height * 4);
    for (let y = 0; y < height; y++) for (let x = 0; x < width; x++) {
        const color = sample((x + .5) / width, (y + .5) / height);
        assert(color.every(Number.isFinite));
        pixels.set(color, 4 * (x + width * y));
    }
    const output = "src/main/resources/assets/sable_orbits/textures/" + path + ".png";
    const encoded = Bun.spawnSync(["ffmpeg", "-v", "error", "-f", "rawvideo", "-pixel_format", "rgba",
        "-video_size", width + "x" + height, "-i", "pipe:0", "-frames:v", "1", "-compression_level", "9",
        "-y", output], {stdin: new Uint8Array(pixels.buffer), stderr: "inherit"});
    assert.equal(encoded.exitCode, 0);
}

const rows = 14;
bake("space/weather", 512, 256 * rows, (u, v) => weather(floor(v * rows), u, v * rows % 1));
mkdirSync("src/main/resources/assets/sable_orbits/textures/block", {recursive: true});
for (const [name, dark, bright] of [
    ["solar_plasma", [221,64,6], [255,236,108]],
    ["solar_granule", [255,148,32], [255,255,214]],
    ["sunspot", [112,29,11], [246,115,31]]
]) {
    bake("block/" + name, 16, 16, (u, v) => {
        const cells = abs(field(u, v, 4, 4));
        const rgb = mix(dark, bright, .22 + 1.65 * cells + noise(u,v,16,16)*.18);
        return [...shade(rgb, 1 + .07 * noise(u,v,8,8)), 255];
    });
}
