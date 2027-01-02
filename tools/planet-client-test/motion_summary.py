#!/usr/bin/env python3
"""Compare genuine moving-platform server telemetry. No game states or packet data are synthesized."""
import argparse, collections, csv, math, statistics


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("csv", help="server-motion.csv from a planetary --case motion run")
    parser.add_argument("--stride", type=float, default=.21168,
                        help="blocks per steady walking step on this fixture (default: 0.21168)")
    args = parser.parse_args()
    grouped = collections.defaultdict(list)
    batches = collections.Counter()
    with open(args.csv, newline="", encoding="utf-8") as stream:
        for row in csv.DictReader(stream):
            if row["grounded"] != "true" or row["phase"] not in {"first", "off", "third", "idle"}:
                continue
            known, plot, world, carry, to_plot, to_world = (
                float(row[k]) for k in ("known_v", "plot_relative_v", "full_d", "point_carry_v",
                                       "known_minus_plot", "known_minus_plot_carry"))
            if row["phase"] == "idle":
                if known < .001 and plot < .001:
                    grouped["stationary"].append((to_plot, to_world, carry))
                continue
            # A low-FPS client often advances multiple walking steps between two server tick samples.
            # Use only steady, near-integral strides; n is inferred, NOT a raw packet counter.
            n = round(plot / args.stride)
            if not 1 <= n <= 12 or abs(plot - n * args.stride) > .035 or abs(known - args.stride) > .04:
                continue
            # Reconstruct vector errors from observed norms/dot products, not differences of speed.
            known_dot_plot = (known**2 + plot**2 - to_plot**2) / 2
            known_dot_carry = (known**2 + world**2 - to_world**2) / 2 - known_dot_plot
            plot_dot_carry = (world**2 - plot**2 - carry**2) / 2
            rel_err2 = known**2 + (plot/n)**2 - 2*known_dot_plot/n
            world_err2 = rel_err2 + carry**2 - 2*known_dot_carry + 2*plot_dot_carry/n
            value = (math.sqrt(max(0, rel_err2)), math.sqrt(max(0, world_err2)), carry)
            grouped["all steady moving"].append(value)
            if n == 1:
                grouped["single step only"].append(value)
            batches[n] += 1
    for name, rows in grouped.items():
        med = [statistics.median(values) for values in zip(*rows)]
        print(f"{name}: {len(rows)} samples; median |known-relative|={med[0]:.6f}, "
              f"|known-relative-carry|={med[1]:.6f}, |carry|={med[2]:.6f} blocks/tick")
    print("Inferred steady steps between samples:", sorted(batches.items()))


if __name__ == "__main__":
    main()
