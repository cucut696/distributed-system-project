
# File: 3_test_tools/analyze_results.py
# Siti Aisah (Performance Analysis & Graph Generation)

import os
import pandas as pd
import numpy as np
import matplotlib.pyplot as plt

CSV_FILES = [
    os.path.join("4_person4_performance", "raw_A.csv"),
    os.path.join("4_person4_performance", "raw_B.csv"),
]

# Load and combine available CSV files from Person 4
dfs = []
for path in CSV_FILES:
    if os.path.exists(path):
        dfs.append(pd.read_csv(path))
        print(f"Loaded: {path}")
    else:
        print(f"Warning: '{path}' not found, skipping.")

if not dfs:
    print("No CSV files found in '4_person4_performance/'. Check the folder and re-run.")
    raise SystemExit(1)

df = pd.concat(dfs, ignore_index=True)

# Normalize warmup column to boolean and filter valid non-warmup FOUND runs
df["warmup_bool"] = df["warmup"].astype(str).str.strip().str.lower() == "true"
df_valid = df[(~df["warmup_bool"]) & (df["final_status"] == "FOUND")].copy()

# Deduplicate per run (Config B has 1 row per server with identical run-level metrics)
run_keys = [
    "timestamp_utc", "config_id", "password_length",
    "servers", "threads_per_server", "total_threads", "repetition"
]
df_runs = df_valid.drop_duplicates(subset=run_keys).copy()

# Compute mean and standard deviation per configuration & password length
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

# Compute speedup, thread-based efficiency, throughput, and overhead
rows = []
for plen, group in summary.groupby("password_length"):
    # Use Config A (1 server, 1 thread) as baseline T1 (or A1 if present)
    t1_row = group[(group["config_id"].isin(["A1", "A"])) & (group["total_threads"] == 1)]
    t1 = t1_row["mean_time"].values[0] if not t1_row.empty else np.nan

    for _, row in group.iterrows():
        td = row["mean_time"]
        total_t = row["total_threads"]
        speedup = (t1 / td) if (not np.isnan(t1) and td > 0) else np.nan
        efficiency = (speedup / total_t * 100.0) if not np.isnan(speedup) else np.nan
        throughput = (row["mean_candidates"] / td) if td > 0 else np.nan

        r = row.to_dict()
        r["speedup"] = speedup
        r["efficiency_pct"] = efficiency
        r["throughput_cps"] = throughput
        rows.append(r)

results = pd.DataFrame(rows)
results.to_csv("analyzed_summary.csv", index=False)
print("\nSaved analyzed summary to 'analyzed_summary.csv'.")
print(results[["password_length", "config_id", "servers", "threads_per_server", "total_threads",
               "runs", "mean_time", "std_time", "speedup", "efficiency_pct", "mean_term_delay"]].to_string(index=False))

# Generate graphs per password length
cfg_order = [c for c in ["A1", "A", "B", "C"] if c in results["config_id"].unique()]

# Graph 1: Mean execution time vs threads per server (with SD error bars)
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

# Graph 2: Observed speedup vs total worker threads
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

# Graph 3: Thread-based efficiency vs total worker threads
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

print("\nAll graphs generated successfully!")