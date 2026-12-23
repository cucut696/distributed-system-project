# File: 3_test_tools/analyze_results.py
# Siti Aisah - Performance Analysis & Full Graph Generation (Config A, B, C)

import os
import pandas as pd
import numpy as np
import matplotlib.pyplot as plt

CSV_FILES = [
    os.path.join("4_person4_performance", "raw_A.csv"),
    os.path.join("4_person4_performance", "raw_B.csv"),
    os.path.join("4_person4_performance", "raw_C.csv"),
]

# 1. Load and combine all available CSV files
dfs = []
for path in CSV_FILES:
    if os.path.exists(path):
        dfs.append(pd.read_csv(path))
        print(f"Loaded: {path}")
    else:
        print(f"Warning: '{path}' not found, skipping.")

if not dfs:
    print("No CSV files found in '4_person4_performance/'.")
    raise SystemExit(1)

df = pd.concat(dfs, ignore_index=True)

# 2. Filter valid non-warmup FOUND runs
df["warmup_bool"] = df["warmup"].astype(str).str.strip().str.lower() == "true"
df_valid = df[(~df["warmup_bool"]) & (df["final_status"] == "FOUND")].copy()

# Deduplicate per run (Config B & C have 1 row per server with identical run-level metrics)
run_keys = [
    "timestamp_utc", "config_id", "password_length",
    "servers", "threads_per_server", "total_threads", "repetition"
]
df_runs = df_valid.drop_duplicates(subset=run_keys).copy()

# 3. Compute run-level summary metrics
summary = (
    df_runs.groupby(["password_length", "config_id", "servers", "threads_per_server", "total_threads"])
    .agg(
        runs=("end_to_end_s", "count"),
        mean_time=("end_to_end_s", "mean"),
        std_time=("end_to_end_s", "std"),
        mean_setup=("setup_s", "mean"),
        mean_candidates=("total_candidates", "mean"),
        mean_term_delay=("termination_delay_s", "mean"),
    )
    .reset_index()
)

# Assignment 1 baseline median times (Ta(N)) from NC3 DS Assignment.docx
A1_BASELINE = {
    4: {1: 87.0851, 2: 96.7740, 4: 73.8368, 6: 78.3124, 8: 65.8471, 10: 54.2569},
    5: {1: 2796.8421, 2: 5220.7190, 4: 6166.4975, 6: 5124.5625, 8: 1007.5587, 10: 2516.1280},
}

rows = []
for plen, group in summary.groupby("password_length"):
    t1_row = group[(group["config_id"].isin(["A1", "A"])) & (group["total_threads"] == 1)]
    t1 = t1_row["mean_time"].values[0] if not t1_row.empty else np.nan
    a1_map = A1_BASELINE.get(int(plen), {})

    for _, row in group.iterrows():
        td = row["mean_time"]
        total_t = row["total_threads"]
        n_threads = int(row["threads_per_server"])
        speedup = (t1 / td) if (not np.isnan(t1) and td > 0) else np.nan
        efficiency = (speedup / total_t * 100.0) if not np.isnan(speedup) else np.nan
        throughput = (row["mean_candidates"] / td) if td > 0 else np.nan

        # Observed architecture overhead: Td(1,N) - Ta(N) (Config A only)
        ta = a1_map.get(n_threads, np.nan) if row["config_id"] == "A" else np.nan
        overhead_s = (td - ta) if not np.isnan(ta) else np.nan
        overhead_pct = (overhead_s / ta * 100.0) if (not np.isnan(ta) and ta > 0) else np.nan

        r = row.to_dict()
        r["speedup"] = speedup
        r["efficiency_pct"] = efficiency
        r["throughput_cps"] = throughput
        r["a1_baseline_s"] = ta
        r["arch_overhead_s"] = overhead_s
        r["arch_overhead_pct"] = overhead_pct
        rows.append(r)

results = pd.DataFrame(rows)
results.round(4).to_csv("analyzed_summary.csv", index=False)
print("\nSaved analyzed summary to 'analyzed_summary.csv'.")
print(results[["password_length", "config_id", "servers", "threads_per_server", "total_threads",
               "runs", "mean_time", "std_time", "speedup", "efficiency_pct",
               "throughput_cps", "a1_baseline_s", "arch_overhead_s", "arch_overhead_pct"]].to_string(index=False))

cfg_order = [c for c in ["A1", "A", "B", "C"] if c in results["config_id"].unique()]

# --- Graph 1: Mean execution time vs threads per server (with SD error bars) ---
for plen, group in results.groupby("password_length"):
    plt.figure(figsize=(8, 5))
    for cfg in cfg_order:
        sub = group[group["config_id"] == cfg].sort_values("threads_per_server")
        if not sub.empty:
            plt.errorbar(
                sub["threads_per_server"], sub["mean_time"],
                yerr=sub["std_time"].fillna(0), marker="o", capsize=4, label=f"Config {cfg}"
            )
    plt.title(f"Mean Execution Time vs Threads per Server ({plen}-char)")
    plt.xlabel("Threads per Server")
    plt.ylabel("Mean End-to-End Time (s)")
    plt.legend()
    plt.grid(True, linestyle="--", alpha=0.6)
    plt.tight_layout()
    plt.savefig(f"graph_exec_time_{plen}char.png", dpi=150)
    plt.close()

# --- Graph 2: Observed speedup vs total worker threads ---
for plen, group in results.groupby("password_length"):
    plt.figure(figsize=(8, 5))
    for cfg in cfg_order:
        sub = group[group["config_id"] == cfg].sort_values("total_threads")
        if not sub.empty:
            plt.plot(sub["total_threads"], sub["speedup"], marker="s", label=f"Config {cfg}")
    plt.title(f"Observed Speedup vs Total Worker Threads ({plen}-char)")
    plt.xlabel("Total Worker Threads")
    plt.ylabel("Speedup (T1 / Td)")
    plt.legend()
    plt.grid(True, linestyle="--", alpha=0.6)
    plt.tight_layout()
    plt.savefig(f"graph_speedup_{plen}char.png", dpi=150)
    plt.close()

# --- Graph 3: Thread-based efficiency vs total worker threads ---
for plen, group in results.groupby("password_length"):
    plt.figure(figsize=(8, 5))
    for cfg in cfg_order:
        sub = group[group["config_id"] == cfg].sort_values("total_threads")
        if not sub.empty:
            plt.plot(sub["total_threads"], sub["efficiency_pct"], marker="^", label=f"Config {cfg}")
    plt.title(f"Thread-Based Efficiency vs Total Worker Threads ({plen}-char)")
    plt.xlabel("Total Worker Threads")
    plt.ylabel("Efficiency (%)")
    plt.legend()
    plt.grid(True, linestyle="--", alpha=0.6)
    plt.tight_layout()
    plt.savefig(f"graph_efficiency_{plen}char.png", dpi=150)
    plt.close()

# --- Graph 4: Equal Total Worker Threads Comparison (Experiment 2: 2, 4, 6, 8, 10) ---
eq_threads = [2, 4, 6, 8, 10]
for plen, group in results.groupby("password_length"):
    sub_eq = group[group["total_threads"].isin(eq_threads)]
    pivot_mean = sub_eq.pivot(index="total_threads", columns="config_id", values="mean_time")
    pivot_mean = pivot_mean.reindex(columns=[c for c in cfg_order if c in pivot_mean.columns])

    if not pivot_mean.empty:
        ax = pivot_mean.plot(kind="bar", figsize=(8, 5), rot=0)
        ax.set_title(f"Execution Time at Equal Total Worker Threads ({plen}-char)")
        ax.set_xlabel("Total Worker Threads")
        ax.set_ylabel("Mean End-to-End Time (s)")
        ax.legend(title="Config")
        ax.grid(axis="y", linestyle="--", alpha=0.6)
        plt.tight_layout()
        plt.savefig(f"graph_equal_threads_{plen}char.png", dpi=150)
        plt.close()

# --- Graph 5: Search Throughput vs Total Worker Threads ---
for plen, group in results.groupby("password_length"):
    plt.figure(figsize=(8, 5))
    for cfg in cfg_order:
        sub = group[group["config_id"] == cfg].sort_values("total_threads")
        if not sub.empty:
            plt.plot(sub["total_threads"], sub["throughput_cps"] / 1e6, marker="d", label=f"Config {cfg}")
    plt.title(f"Search Throughput vs Total Worker Threads ({plen}-char)")
    plt.xlabel("Total Worker Threads")
    plt.ylabel("Throughput (Million Candidates / s)")
    plt.legend()
    plt.grid(True, linestyle="--", alpha=0.6)
    plt.tight_layout()
    plt.savefig(f"graph_throughput_{plen}char.png", dpi=150)
    plt.close()

# --- Graph 6: Actual Workload Distribution per Server (Config B & C) ---
df_multi = df_valid[df_valid["config_id"].isin(["B", "C"])].copy()
if not df_multi.empty:
    for plen, group in df_multi.groupby("password_length"):
        dist = (
            group.groupby(["config_id", "server_id"])
            .agg(
                mean_assigned=("assigned_count", "mean"),
                mean_evaluated=("candidates_evaluated", "mean"),
            )
            .reset_index()
        )
        dist["label"] = dist["config_id"] + " - S" + dist["server_id"].astype(str)
        x = np.arange(len(dist))
        w = 0.35

        plt.figure(figsize=(8, 5))
        plt.bar(x - w/2, dist["mean_assigned"] / 1e6, width=w, label="Assigned Count")
        plt.bar(x + w/2, dist["mean_evaluated"] / 1e6, width=w, label="Actual Evaluated")
        plt.xticks(x, dist["label"])
        plt.title(f"Workload Distribution per Server ({plen}-char)")
        plt.xlabel("Configuration & Server ID")
        plt.ylabel("Candidates (Millions)")
        plt.legend()
        plt.grid(axis="y", linestyle="--", alpha=0.6)
        plt.tight_layout()
        plt.savefig(f"graph_workload_dist_{plen}char.png", dpi=150)
        plt.close()

print("\nAll mandatory graphs generated successfully!")