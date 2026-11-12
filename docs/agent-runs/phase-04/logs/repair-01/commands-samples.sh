#!/bin/bash
# Wave D part 2.1: the wave-3 local runs again, on the repository samples with manifest labels.
# A and B: same input, run IDs a... and b..., default caps (50, 1000), 2 reducers.
# C: negative control, run ID c..., caps 5 and 3. D: low caps 5 and 2, run ID d....
set -uo pipefail
cd /home/majorandres/scholarchain
R=/home/majorandres/scholarchain/modules/hadoop/target/repair-01-runs
A64=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa
B64=bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb
C64=cccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccccc
D64=dddddddddddddddddddddddddddddddddddddddddddddddddddddddddddddddd
bash modules/hadoop/scripts/run-local-chain.sh A $A64 50 1000 2 > $R/log-A.txt 2>&1; echo "A exit $?" >> $R/status.txt
bash modules/hadoop/scripts/run-local-chain.sh B $B64 50 1000 2 > $R/log-B.txt 2>&1; echo "B exit $?" >> $R/status.txt
bash modules/hadoop/scripts/run-local-chain.sh C $C64 5 3 2 > $R/log-C.txt 2>&1; echo "C exit $?" >> $R/status.txt
bash modules/hadoop/scripts/run-local-chain.sh D $D64 5 2 2 > $R/log-D.txt 2>&1; echo "D exit $?" >> $R/status.txt
O=modules/hadoop/target/local-chain
sbt "hadoop/Test/runMain org.scholarchain.hadoop.RunCompare $PWD/$O/run-A sc-run:v1:$A64 $PWD/$O/run-B sc-run:v1:$B64" > $R/compare-AB.txt 2>&1; echo "AB exit $?" >> $R/status.txt
sbt "hadoop/Test/runMain org.scholarchain.hadoop.RunCompare $PWD/$O/run-A sc-run:v1:$A64 $PWD/$O/run-C sc-run:v1:$C64" > $R/compare-AC.txt 2>&1; echo "AC exit $?" >> $R/status.txt
echo done >> $R/status.txt
