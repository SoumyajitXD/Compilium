"""Chronological one-step frame-interval replay; CSV column is frame_ms.

Each prediction precedes observation of its target. No recorded data is included;
--synthetic is a reproducible algorithm sanity check, not Minecraft performance evidence.
"""
import argparse
import csv
import math
from collections import deque


def replay(values):
    last = None
    ewma = None
    mean = previous = cross = square = 0.0
    window = deque(maxlen=20)
    errors = {name: [] for name in ('last', 'moving_mean', 'ewma', 'dev2_lag')}
    for value in values:
        if not math.isfinite(value) or not 0 < value <= 10000:
            continue
        if last is not None:
            coefficient = max(-.95, min(.95, cross / (square + 4.0)))
            predictions = {'last': last, 'moving_mean': sum(window) / len(window),
                           'ewma': ewma, 'dev2_lag': max(.01, min(10000, mean + coefficient * (previous - mean)))}
            for name, prediction in predictions.items():
                errors[name].append(abs(prediction - value))
            deviation, next_deviation = previous - mean, value - mean
            cross = .95 * cross + .05 * deviation * next_deviation
            square = .95 * square + .05 * deviation * deviation
            mean += .05 * (value - mean)
            ewma += .05 * (value - ewma)
        else:
            mean = ewma = value
        previous = last = value
        window.append(value)
    return {name: (len(e), sum(e) / len(e) if e else math.nan) for name, e in errors.items()}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    source = parser.add_mutually_exclusive_group(required=True)
    source.add_argument('--csv')
    source.add_argument('--synthetic', action='store_true')
    args = parser.parse_args()
    if args.synthetic:
        values = [16 + 2 * math.sin(i / 15) + (8 if 200 <= i < 300 else 0)
                  + (25 if i % 97 == 0 else 0) for i in range(500)]
    else:
        with open(args.csv, newline='', encoding='utf-8-sig') as stream:
            values = [float(row['frame_ms']) for row in csv.DictReader(stream)]
    for name, (n, mae) in replay(values).items():
        print(f'{name}: n={n}, one-step MAE={mae:.4f} ms')


if __name__ == '__main__':
    main()
