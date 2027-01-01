# Routing comparison on real models

Measured on 2027-01-01T14:25:40.285337900Z with claude -p, tools off, 5 toy tasks, one answer per task and tier. These are single measurements, not averages.

## Summary per tier

| Tier | Model | Correct | Tokens | Cost (USD) | Avg seconds |
|---|---|---|---|---|---|
| light | claude-haiku-5-5 | 4/5 | 20050 | $0.0014 | 1.8 |
| mid | claude-sonnet-5-5 | 5/5 | 15925 | $0.0217 | 1.9 |
| strong | claude-opus-5-5 | 5/5 | 16285 | $0.0439 | 2.2 |

## Every answer

| Task | Tier | Correct | Tokens | Cost (USD) | Seconds | Note |
|---|---|---|---|---|---|---|
| t1 | light | yes | 4001 | $0.0007 | 1.8 | |
| t2 | light | yes | 4010 | $0.0002 | 1.9 | |
| t3 | light | yes | 4006 | $0.0002 | 1.7 | |
| t4 | light | yes | 4008 | $0.0002 | 1.7 | |
| t5 | light | no | 4025 | $0.0002 | 1.7 | |
| t1 | mid | yes | 3177 | $0.0102 | 1.9 | |
| t2 | mid | yes | 3186 | $0.0029 | 1.8 | |
| t3 | mid | yes | 3182 | $0.0028 | 2.0 | |
| t4 | mid | yes | 3184 | $0.0029 | 1.9 | |
| t5 | mid | yes | 3196 | $0.0029 | 1.9 | |
| t1 | strong | yes | 3249 | $0.0210 | 2.7 | |
| t2 | strong | yes | 3258 | $0.0057 | 1.8 | |
| t3 | strong | yes | 3254 | $0.0057 | 2.1 | |
| t4 | strong | yes | 3256 | $0.0057 | 2.6 | |
| t5 | strong | yes | 3268 | $0.0058 | 2.0 | |
