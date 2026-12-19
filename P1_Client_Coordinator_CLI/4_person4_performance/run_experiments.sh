#!/bin/bash
# File: 4_person4_performance/run_experiments.sh
# Angella Audrey Tinggang (Performance Measurement & Experiment Automation)

# --- 1. EXPERIMENT CONFIGURATION ---
# Set CONFIG_ID to "A" (1 server), "B" (2 servers, same host), or "C" (2 hosts)
CONFIG_ID="B"
SERVERS=2 # 1 for Config A, 2 for Config B or C
WARMUP_RUNS=1 # Number of warm-up runs (excluded from averages)
REPS=3 # Minimum 3 measured repetitions per configuration

# Output paths for raw CSV data and error/timeout logs
OUT_CSV="4_person4_performance/raw_${CONFIG_ID}.csv"
ERR_LOG="4_person4_performance/errors_${CONFIG_ID}.log"

# --- 2. TEST CASES (Format: "password_length:md5_hash") ---
# Official 4- and 5-character MD5 hashes for Experiments 1 and 2
TEST_CASES=(
"4:9d64f0e38b080d131c1a27140df4e13b"
"5:e76b29d2dfffb1a327d49a797d34c8a7"
)

# --- 3. THREAD COUNTS PER SERVER ---
# Experiment 1: 1, 2, 4, 6, 8, 10 threads/server
# Experiment 2 (extra runs for B & C): 2x3 and 2x5 for matched total-thread comparison
if [ "$SERVERS" -eq 1 ]; then
THREADS_LIST=(1 2 4 6 8 10)
else
THREADS_LIST=(1 2 3 4 5 6 8 10)
fi

# Ensure output directory exists
mkdir -p 4_person4_performance

echo "================================================================="
echo "Starting experiments | Config: $CONFIG_ID | Servers: $SERVERS"
echo "CSV Output : $OUT_CSV"
echo "Error Log : $ERR_LOG"
echo "================================================================="

# --- 4. MAIN EXPERIMENT LOOP ---
for tc in "${TEST_CASES[@]}"; do
LEN="${tc%%:*}" # Extract password length before ':'
HASH="${tc##*:}" # Extract MD5 hash after ':'

for T in "${THREADS_LIST[@]}"; do
echo ">>> [INFO] Length=$LEN | Servers=$SERVERS | Threads/Server=$T"

# (a) JVM Warm-up: uses --rep >= 1 and --warmup flag so P3 can exclude it from averages
for ((w=1; w<=WARMUP_RUNS; w++)); do
echo " -> Warm-up run $w/$WARMUP_RUNS..."
if ! java -cp out SearchClient "$HASH" "$LEN" "$SERVERS" "$T" \
--csv "$OUT_CSV" --config-id "$CONFIG_ID" --rep "$w" --warmup; then
echo "[$(date -u +"%Y-%m-%dT%H:%M:%SZ")] WARN: Warm-up failed | Config=$CONFIG_ID | Len=$LEN | T=$T" >> "$ERR_LOG"
fi
done

# (b) Measured repetitions (minimum 3 runs for reliable timing data)
for ((r=1; r<=REPS; r++)); do
echo " -> Measured run $r/$REPS..."
if ! java -cp out SearchClient "$HASH" "$LEN" "$SERVERS" "$T" \
--csv "$OUT_CSV" --config-id "$CONFIG_ID" --rep "$r"; then
echo "[$(date -u +"%Y-%m-%dT%H:%M:%SZ")] ERROR: Run failed/timed out | Config=$CONFIG_ID | Len=$LEN | T=$T | Rep=$r" >> "$ERR_LOG"
fi
done
done
done

echo "================================================================="
echo "Experiments completed!"
echo "Raw CSV saved to : $OUT_CSV"
echo "Error log (if any) : $ERR_LOG"
echo "================================================================="
