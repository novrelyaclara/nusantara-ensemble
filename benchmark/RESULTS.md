# Arranger benchmark

Each song is arranged for every group size that is smaller than its number of pitches, from 2 people for
folk songs and 4 for chorales, up to 20. A note is lost when its player is still busy with another
instrument (see `Playability.java`). All songs are played at 100 beats per minute.

## Folk songs (Essen collection, one melody)

| | |
| --- | --- |
| Songs | 8,469 |
| Arrangements measured | 50,328 |
| Notes lost, dealt out like cards | 2.8% |
| Notes lost, neighbouring pitches together | 13.0% |
| **Notes lost, arranged** | **1.4%** |
| Fewer lost notes than dealing | 50.4% |
| Fewer lost notes than the better simple method | 50.4% |
| Arrangements with no lost note: dealt / arranged | 67.0% / 83.4% |
| Average smallest group that loses nothing: dealt / arranged | 3.6 / 2.9 people |
| Proven that no split has fewer colliding pairs | 100.0% |
| Worse than dealing (ruled out by design) | 0.0% |
| Time per arrangement: median / 99% | 1.3 / 6.7 ms |

Notes lost by group size:

| People | Arrangements | Dealt | Neighbours | Arranged |
| --- | --- | --- | --- | --- |
| 2 | 8,469 | 11.4% | 23.2% | 7.8% |
| 3 | 8,441 | 3.5% | 18.5% | 0.9% |
| 4 | 8,288 | 1.5% | 14.7% | 0.1% |
| 5 | 7,816 | 0.8% | 11.3% | 0.0% |
| 6 | 6,695 | 0.3% | 8.1% | 0.0% |
| 7 | 5,030 | 0.1% | 6.0% | 0.0% |
| 8 | 2,956 | 0.1% | 4.4% | 0.0% |
| 9 | 1,489 | 0.0% | 3.7% | 0.0% |
| 10 | 686 | 0.0% | 2.9% | 0.0% |
| 11 | 279 | 0.0% | 2.4% | 0.0% |
| 12 | 120 | 0.0% | 2.3% | 0.0% |
| 13 | 35 | 0.0% | 3.2% | 0.0% |
| 14 | 17 | 0.0% | 2.5% | 0.0% |
| 15 | 5 | 0.0% | 2.4% | 0.0% |
| 16 | 1 | 0.0% | 0.0% | 0.0% |
| 17 | 1 | 0.0% | 0.0% | 0.0% |

## Bach chorales (four voices at once)

| | |
| --- | --- |
| Songs | 408 |
| Arrangements measured | 6,936 |
| Notes lost, dealt out like cards | 14.9% |
| Notes lost, neighbouring pitches together | 14.1% |
| **Notes lost, arranged** | **5.0%** |
| Fewer lost notes than dealing | 66.4% |
| Fewer lost notes than the better simple method | 64.6% |
| Arrangements with no lost note: dealt / arranged | 1.9% / 52.4% |
| Average smallest group that loses nothing: dealt / arranged | 22.4 / 12.1 people |
| Proven that no split has fewer colliding pairs | 99.7% |
| Worse than dealing (ruled out by design) | 0.0% |
| Time per arrangement: median / 99% | 2.6 / 93.6 ms |

Notes lost by group size:

| People | Arrangements | Dealt | Neighbours | Arranged |
| --- | --- | --- | --- | --- |
| 4 | 408 | 40.2% | 37.0% | 29.1% |
| 5 | 408 | 33.7% | 30.0% | 19.8% |
| 6 | 408 | 29.6% | 25.8% | 13.2% |
| 7 | 408 | 25.9% | 22.1% | 8.8% |
| 8 | 408 | 19.8% | 19.3% | 5.6% |
| 9 | 408 | 15.3% | 17.0% | 3.5% |
| 10 | 408 | 13.4% | 14.6% | 2.2% |
| 11 | 408 | 13.0% | 12.7% | 1.3% |
| 12 | 408 | 11.9% | 11.1% | 0.8% |
| 13 | 408 | 10.4% | 9.8% | 0.4% |
| 14 | 408 | 9.6% | 8.3% | 0.2% |
| 15 | 408 | 8.3% | 7.7% | 0.1% |
| 16 | 408 | 6.6% | 6.9% | 0.0% |
| 17 | 408 | 5.7% | 5.9% | 0.0% |
| 18 | 408 | 4.1% | 5.1% | 0.0% |
| 19 | 408 | 3.2% | 3.8% | 0.0% |
| 20 | 408 | 2.2% | 3.3% | 0.0% |

