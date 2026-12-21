#!/bin/sh
set -e

mkdir -p out

javac -d out \
    1_contract_shared/*.java \
    2_person1_client/*.java \
    2_person2_server/*.java \
    3_test_tools/*.java

echo "Compilation successful."
