#!/bin/bash
set -eu
python3 models.py
mkdir -p local
for model in en-fa.tzf tinylid.bin vad; do
    gzip -dc "assets/$model.gz" > "local/$model"
done
cargo test --release -- --nocapture
