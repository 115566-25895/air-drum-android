#!/usr/bin/env python3
"""
空气鼓大作业 B8 统一测试协议自动评分脚本（计算 B2–B6 指标）
日志格式：HIT,<槌编号>,<毫秒时间戳>,<velocity 0-127>,<音区/音色名>

使用示例：
  python3 scripts/evaluate_metrics.py --b2 B2_detect.txt --stick L --expected 50
  python3 scripts/evaluate_metrics.py --b3 B3_false.txt
  python3 scripts/evaluate_metrics.py --b4-light B4_light.txt --b4-med B4_med.txt --b4-heavy B4_heavy.txt
  python3 scripts/evaluate_metrics.py --b5 B5_roll.txt --stick L
  python3 scripts/evaluate_metrics.py --b6 B6_sync.txt
"""
import argparse
from dataclasses import dataclass
from typing import List


@dataclass
class Hit:
    stick_id: str
    ts_ms: int
    velocity: int
    drum: str


def load_hits(path: str) -> List[Hit]:
    hits: List[Hit] = []
    with open(path, "r", encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if not line.startswith("HIT,"):
                continue
            parts = line.split(",")
            if len(parts) < 5:
                continue
            hits.append(
                Hit(
                    stick_id=parts[1].strip(),
                    ts_ms=int(parts[2].strip()),
                    velocity=int(parts[3].strip()),
                    drum=parts[4].strip(),
                )
            )
    hits.sort(key=lambda h: h.ts_ms)
    return hits


def eval_b2(path: str, stick: str, expected_hits: int, beat_ms: float = 1000.0):
    hits = [h for h in load_hits(path) if (not stick or h.stick_id == stick)]
    missed = 0
    duplicates = 0
    for i in range(1, len(hits)):
        dt = hits[i].ts_ms - hits[i - 1].ts_ms
        if dt < 300:
            duplicates += 1
        else:
            gap = round(dt / beat_ms) - 1
            if gap > 0:
                missed += gap
    rate = (expected_hits - missed) / expected_hits
    passed = rate >= 0.90
    print(
        f"[B2 检出率] 有效行数={len(hits)}, 漏击={missed}, 重复触发(<300ms)={duplicates}, "
        f"检出率={rate * 100:.1f}% -> {'达标' if passed else '未达标'} (要求 >=90%)"
    )


def eval_b3(path: str):
    hits = load_hits(path)
    passed = len(hits) <= 3
    print(f"[B3 误触发] 60秒内 HIT 行数={len(hits)} -> {'达标' if passed else '未达标'} (要求 <=3)")


def eval_b4(light_path: str, med_path: str, heavy_path: str):
    def mean_vel(p: str) -> float:
        hs = load_hits(p)
        return sum(h.velocity for h in hs) / len(hs) if hs else 0.0

    vl, vm, vh = mean_vel(light_path), mean_vel(med_path), mean_vel(heavy_path)
    passed = vl < vm < vh
    print(
        f"[B4 力度分级] 轻={vl:.1f}, 中={vm:.1f}, 重={vh:.1f} -> "
        f"{'达标' if passed else '未达标'} (要求 轻 < 中 < 重)"
    )


def eval_b5(path: str, stick: str):
    hits = [h for h in load_hits(path) if (not stick or h.stick_id == stick)]
    if len(hits) < 2:
        print("[B5 滚奏速度] 击打数不足 2 次，无法计算")
        return
    duration_ms = hits[-1].ts_ms - hits[0].ts_ms
    speed = (len(hits) - 1) / duration_ms * 1000.0 if duration_ms > 0 else 0.0
    passed = speed >= 4.0
    print(
        f"[B5 滚奏速度] 击打数={len(hits)}, 时长={duration_ms}ms, 速度={speed:.2f} 次/秒 -> "
        f"{'达标' if passed else '未达标'} (要求 >=4 次/秒)"
    )


def eval_b6(path: str, window_ms: int = 50):
    hits = load_hits(path)
    used = [False] * len(hits)
    pairs = 0
    for i in range(len(hits)):
        if used[i]:
            continue
        for j in range(i + 1, len(hits)):
            if used[j]:
                continue
            if hits[j].ts_ms - hits[i].ts_ms > window_ms:
                break
            if hits[j].stick_id != hits[i].stick_id:
                used[i] = True
                used[j] = True
                pairs += 1
                break
    passed = pairs >= 8
    print(
        f"[B6 双槌同步] 总行数={len(hits)}, <={window_ms}ms 异槌配对数={pairs}/10 -> "
        f"{'达标' if passed else '未达标'} (要求 >=8/10)"
    )


def main():
    parser = argparse.ArgumentParser(description="空气鼓 B2–B6 验收日志自动计算脚本")
    parser.add_argument("--b2", help="B2 检出率日志文件")
    parser.add_argument("--expected", type=int, default=50, help="B2 预期总击打数（默认 50，或按 20）")
    parser.add_argument("--stick", default="", help="过滤指定槌编号，如 L 或 R")
    parser.add_argument("--b3", help="B3 误触发日志文件")
    parser.add_argument("--b4-light", help="B4 轻击日志文件")
    parser.add_argument("--b4-med", help="B4 中击日志文件")
    parser.add_argument("--b4-heavy", help="B4 重击日志文件")
    parser.add_argument("--b5", help="B5 滚奏日志文件")
    parser.add_argument("--b6", help="B6 双槌同时敲击日志文件")
    args = parser.parse_args()

    if args.b2:
        eval_b2(args.b2, args.stick, args.expected)
    if args.b3:
        eval_b3(args.b3)
    if args.b4_light and args.b4_med and args.b4_heavy:
        eval_b4(args.b4_light, args.b4_med, args.b4_heavy)
    if args.b5:
        eval_b5(args.b5, args.stick)
    if args.b6:
        eval_b6(args.b6)


if __name__ == "__main__":
    main()
