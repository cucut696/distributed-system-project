# File: 3_test_tools/analyze_results.py
# Siti Aisah (Performance Analysis & Graph Generation)

import pandas as pd
import numpy as np
import matplotlib.pyplot as plt

CSV_FILE = "raw_results.csv"

try:
    df = pd.read_csv(CSV_FILE)
except FileNotFoundError:
    print(f"File '{CSV_FILE}' not found. Place Person 4's CSV in this folder and re-run.")
    raise SystemExit(1)

# Exclude warm-up runs and separate failed/timed-out trials
df_valid = df[(df["warmup"] == False) & (df["status"] == "FOUND")].copy()

# Compute mean and std dev per configuration
summary = (
    df_valid.groupby(["test_case", "config_id", "servers", "threads_per_server", "total_threads"])
    .agg(
        mean_time=("end_to_end_sec", "mean"),
        std_time=("end_to_end_sec", "std"),
        mean_candidates=("total_candidates", "mean"),
        mean_term_delay=("termination_delay_sec", "mean"),
    )
    .reset_index()
)

# Compute speedup, thread-based efficiency, throughput, and architecture overhead
rows = []
for tc, group in summary.groupby("test_case"):
    # Assignment 1 single-thread baseline (T1)
    t1_row = group[(group["config_id"] == "A1") & (group["total_threads"] == 1)]
    t1 = t1_row["mean_time"].values[0] if not t1_row.empty else np.nan

    for _, row in group.iterrows():
        td = row["mean_time"]
        total_t = row["total_threads"]
        speedup = (t1 / td) if (not np.isnan(t1) and td > 0) else np.nan
        efficiency = (speedup / total_t * 100.0) if not np.isnan(speedup) else np.nan
        throughput = (row["mean_candidates"] / td) if td > 0 else np.nan

        # Observed architecture overhead: Td(1, N) - Ta(N)
        overhead = np.nan
        if row["config_id"] == "A":
            ta_row = group[(group["config_id"] == "A1") & (group["threads_per_server"] == row["threads_per_server"])]
            if not ta_row.empty:
                overhead = td - ta_row["mean_time"].values[0]

        r = row.to_dict()
        r["speedup"] = speedup
        r["efficiency_pct"] = efficiency
        r["throughput_cps"] = throughput
        r["overhead_sec"] = overhead
        rows.append(r)

results = pd.DataFrame(rows)
results.to_csv("analyzed_summary.csv", index=False)
print("Saved analyzed summary to 'analyzed_summary.csv'.")

# Graph 1: Mean execution time vs threads per server (with SD error bars)
for tc, group in results.groupby("test_case"):
    plt.figure(figsize=(8, 5))
    for cfg in ["A1", "A", "B", "C"]:
        sub = group[group["config_id"] == cfg].sort_values("threads_per_server")
        if not sub.empty:
            plt.errorbar(
                sub["threads_per_server"], sub["mean_time"],
                yerr=sub["std_time"].fillna(0), marker="o", capsize=4, label=f"Config {cfg}"
            )
    plt.title(f"Execution Time vs Threads per Server ({tc})")
    plt.xlabel("Threads per Server")
    plt.ylabel("Mean End-to-End Time (s)")
    plt.legend()
    plt.grid(True, linestyle="--", alpha=0.6)
    plt.tight_layout()
    plt.savefig(f"graph_exec_time_{tc}.png", dpi=150)
    plt.close()

# Graph 2: Observed speedup vs total worker threads
for tc, group in results.groupby("test_case"):
    plt.figure(figsize=(8, 5))
    for cfg in ["A1", "A", "B", "C"]:
        sub = group[group["config_id"] == cfg].sort_values("total_threads")
        if not sub.empty:
            plt.plot(sub["total_threads"], sub["speedup"], marker="s", label=f"Config {cfg}")
    plt.title(f"Observed Speedup vs Total Worker Threads ({tc})")
    plt.xlabel("Total Worker Threads")
    plt.ylabel("Speedup (T1 / Td)")
    plt.legend()
    plt.grid(True, linestyle="--", alpha=0.6)
    plt.tight_layout()
    plt.savefig(f"graph_speedup_{tc}.png", dpi=150)
    plt.close()

# Graph 3: Thread-based efficiency vs total worker threads
for tc, group in results.groupby("test_case"):
    plt.figure(figsize=(8, 5))
    for cfg in ["A1", "A", "B", "C"]:
        sub = group[group["config_id"] == cfg].sort_values("total_threads")
        if not sub.empty:
            plt.plot(sub["total_threads"], sub["efficiency_pct"], marker="^", label=f"Config {cfg}")
    plt.title(f"Thread-Based Efficiency vs Total Worker Threads ({tc})")
    plt.xlabel("Total Worker Threads")
    plt.ylabel("Efficiency (%)")
    plt.legend()
    plt.grid(True, linestyle="--", alpha=0.6)
    plt.tight_layout()
    plt.savefig(f"graph_efficiency_{tc}.png", dpi=150)
    plt.close()

print("All graphs generated successfully.")