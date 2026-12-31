# Sector Exchange 1.1.1 verification

Run `./build.ps1 -Package -Bench` for Starsector 0.98.5a-RC10. The release build passed **4,347 assertions per configuration** with bundled Java 17.0.10, Java 28-beta using the game's XStream and Java 28-beta with Mikohime's XStream. All seven files in the extracted release matched the build inputs.

## Regression checks

- In the original refinery outage example APC closed at 86.00 cr on 7 January in all four runs, covering save/reload and uninterrupted play in both execution modes. Additional cases saved during an existing refresh with a newer notification waiting.
- With APC unavailable only on 31 March, the first 30 days earned 116,129.03 cr. The company distributed 58,064.51 cr and retained 58,064.52 cr. The June quarter reported three months. Tests also covered an entirely missing month and quarter, repeated settlement, and correction of invalid older quarter totals.
- A 48-company refresh used eight reads in the first frame and eight across the date change that previously forced 40. Tests compare each company's complete price history against dated reference inputs, including a saved backlog. Loading and explicit save preparation can still complete full passes.
- The suite checks RC10 resource conditions for extraction and agriculture, the output types of manufacturing industries, actual supply versus imports, and IPG's transition to organics with pending historical data.
- An incoming fixed ticker AGM displaced a generated company to AGM3 while another company retained AGM2. Positions and cost were unchanged. Reloading neither moved the ticker again nor repeated the announcement.

## 48-stock performance

In three synthetic 90-day trials the 95th percentile of the busiest campaign-thread call per day was 52.3, 60.6 and 61.2 µs with the worker active. The synchronous results were 15.1, 18.8 and 45.7 µs. At the 99th percentile the largest observed worker-mode result was 97.8 µs and the largest synchronous result was 2,270.1 µs. Both modes finished with matching credits and serialized books at all four tested sizes. This benchmark uses synthetic market observations. It excludes live industry lookups and UI rendering.

## In-game save upgrade

The isolated Java 17 test loaded a copy of the 1.1.0 campaign under RC10, saved it as schema 5 and quickloaded it. The 40 companies preserved holdings, cost, prices, account totals, quarterly accumulators and price histories. KZM retained 110 shares and MAF retained 100. IPG's new signal showed organics availability 4 at Cethlenn. The test used Sector Exchange alone.

After seven days of fast-forward, the second save contained 280 additional price observations across those 40 companies. No listing was suspended or flagged for a production disruption. The installed files were verified after updating. The launcher selection and exchange settings retained their original hashes.

# Sector Exchange 1.1.0 verification archive

The release targets Starsector 0.98.5a-RC10. Run `./build.ps1 -Package -Bench` with the paths described in [README.md](README.md). The suite passed **4,073 assertions per configuration** on Java 17.0.10 and Java 28-beta with the game's XStream library, and on Java 28 with Mikohime's XStream 1.4.21. Java 28 warned about a deprecated XStream API.

## Listings and migration

- Checked every fixed company's affiliation, size, industry and commodity against the installed RC10 data. Tested migration with a 35-day pending interval, an existing position and repeated registration. New companies receive their first close after admission.
- Exercised the campaign scheduler in worker and synchronous modes. Tested disabling, enabling, saving during a partial refresh, resuming, lowering the limit and reaching capacity. Both modes ended with identical serialized financial state.
- Tested generation with public market interfaces and artificial supply. Cases include disrupted production, zero output, a custom producer, duplicate operations, a broken market, hidden and player colonies, identifier collisions and an eligible producer beyond the first inspection window.
- A generated holding earned a dividend and accumulated 31 days of history after discovery was switched off. A missing market suspended trading while retaining the holding. Reinstating it resumed trading.

## Performance with the expanded roster

Synthetic Java 17 measurements on the same Windows machine as 1.0. The table reports the 95th percentile in microseconds. The day and month columns measure financial calculations alone after 365 warm-up days and over 1,095 measured days. The last two columns give ranges across three 90-day trials, each timing the busiest campaign-thread call per day. Every trial included polling, application of completed results and time for the observation refresh to finish. Simulation and idle waits between frames were excluded.

| Stocks | Snapshot | Ordinary day | Month end | Synchronous hook | Worker mode hook |
|---:|---:|---:|---:|---:|---:|
| 8 | 5.8 | 2.5 | 13.2 | 8.4–21.7 | 40.8–77.4 |
| 32 | 7.6 | 4.9 | 18.7 | 13.4–20.6 | 41.3–48.4 |
| 48 | 18.1 | 7.1 | 9.9 | 11.9–28.7 | 54.7–63.6 |
| 64 | 29.2 | 13.0 | 42.4 | 26.7–32.7 | 71.8–80.6 |

The 48-stock trial used all 32 fixed stocks plus 16 generated stocks. The worker mode kept financial calculations on one background thread. The synchronous path had less overhead in these trials. Synthetic discovery from a list of 500 markets took 26.8 µs at p95 for four admissions, including the list copy and excluding the live API reads to initialize observations. The review inspects up to 12 candidates. Its list copy still scales with market count. No discovery calls occurred while disabled or after reaching the limit.

These timings use synthetic market data and exclude rendering. They do not establish an FPS guarantee for a live game or a heavily modded sector.

## Live 1.1.0 upgrade and discovery

The bundled Java 17 runtime loaded an isolated copy of a 1.0.0 campaign under RC10 at 1280×720 with only Sector Exchange enabled. The game displayed the minor version warning. All 32 fixed companies loaded without suspensions. The original KZM holding and its ten reserved shares survived migration. The second overview page showed the new listings.

1. On 2 April 206, enabling automatic listings added Asher Mining Union, Mairaath Provisioners, Port Tse Franchise Station Mining Union and Athulf Mining Union. Buying 100 MAF shares cost 5,743.33 cr including fees.
2. At month end MAF paid 32.17 cr and KZM paid 106.67 cr. The existing subscription settled and brought KZM to 110 shares.
3. On 2 May the next review automatically added four more companies. Quicksave and quickload preserved all 40 listings, both positions, the next review date and the 31-point MAF chart. The MAF close was 56.31 cr.

The 30-day diagnostics recorded a maximum routine observation slice of 0.129 ms, 0.214 ms applying results, 1.997 ms calculating on the worker and a peak queue depth of one. Initial loading took 1.382 ms for the observation pass. Those counters exclude the discovery review itself and rendering. The game test used diagnostics enabled. All 24 compiled JAR entries matched the release. The final data file uses the display names Nova Maxios and Citadel Arcadia. Java 28 received automated coverage for 1.1.0. This campaign test did not load the installed third-party mod list.

## Version 1.0.0 verification archive

Target Starsector 0.98.5a-RC10 on Windows x64. Use disposable save, mod, log and screenshot directories for game testing. The test campaign had only Sector Exchange enabled.

### Original automated checks

The 1.0.0 run passed **3,825 assertions per configuration** on the bundled Java 17.0.10 and Temurin 28-beta+29 with the game's XStream library, and again on Java 28 with Mikohime's XStream 1.4.21. Java 28 emitted a deprecation warning from XStream. The packaging step compares the archived files with the staged mod. A second source build matched all 21 JAR entries by SHA-256.

- The accounting fixture uses the guide's 1,000-share purchase, 500 cr dividend, partial sale and repricing. It checks the resulting 2,220 cr total loss.
- Other checks include same-day resale, trading around the dividend cutoff, partial months, outside shareholder distributions, insufficient cash, changed orders and large floating-point balances.
- Simulated market changes cover a local outage, a rival outage, lost ownership, missing listings, a suspended building site and recovery. Project checks cover escrow, refunds, dilution, strategic investors, founder locks, public offerings and votes.
- Serialization checks include a pending 95-day catch-up, a reserved allocation, migration and refusal of a newer schema. The fixture compares serialized results across worker and synchronous modes and rejects off-thread campaign calls.
- The stress run reconciles fleet cash, settlement change, cost, dividends, realized and unrealized results over 1,800 simulated days. Price, ledger and news histories have fixed limits.

- Fault tests delay a worker across several cutoffs, deliver a duplicate result and force an exception. They check the save lock, diagnostics, synchronous recovery, ledger and price history, disposal of retired workers and handling of missing definitions.

### One-year replay

A seeded 365-day replay compared each close and the serialized state across runs. The table shows APC with a 1,000-share position. The February outage lowered sales and halted the dividend. A control run with uninterrupted production paid more over the year. IPG price history was identical across the outage and control runs.

| Period ending | Sales, cr | Close, cr | Dividend to player, cr |
|---|---:|---:|---:|
| January 31 | 800,000 | 99.07 | 600.00 |
| February 28 | 256,000 | 73.34 | 0.00 |
| June 30 | 835,200 | 92.13 | 576.25 |
| December 31 | 896,000 | 96.45 | 572.23 |

### Performance

Measured on an Intel Core Ultra 9 290HX Plus with the bundled Java 17 runtime. Timings vary by system and background load.

| Synthetic listings | Copy p95, µs | Ordinary day p95, µs | Month end p95, µs |
|---:|---:|---:|---:|
| 8 | 5.9 | 3.7 | 12.2 |
| 50 | 12.2 | 11.3 | 29.1 |
| 150 | 36.3 | 17.8 | 39.6 |
| 500 | 63.6 | 353.4 | 369.1 |

The first benchmark warms up for 365 days and times another 1,095. It excludes live market reads, UI rendering, and thread scheduling.

The second benchmark drives the actual campaign script with eight synthetic market observations. Each day has 120 idle calls and a close. After 90 warm-up days, three 90-day trials measure the slowest campaign-thread call for each day, including polling and publication. The wait between polls is excluded. Final fleet balances and serialized books matched.

| Execution | Trial | Median, µs | p95, µs | p99, µs |
|---|---:|---:|---:|---:|
| Synchronous | 1 | 3.7 | 16.4 | 60.4 |
| Synchronous | 2 | 3.5 | 18.2 | 89.4 |
| Synchronous | 3 | 2.4 | 14.5 | 36.6 |
| Worker | 1 | 32.1 | 61.6 | 158.3 |
| Worker | 2 | 30.6 | 66.7 | 98.5 |
| Worker | 3 | 23.0 | 42.1 | 59.8 |

At eight listings the handoff overhead exceeded the cost of the arithmetic in these trials. Idle calls were near the clock resolution in both modes. A single daemon worker is enabled by default to keep calculations off the campaign thread. Setting `background` to `false` uses the same model on the campaign thread.

An early live Java 17 diagnostic run recorded maxima of 1.661 ms for market sampling including startup, 0.252 ms for applying results and 2.425 ms for off-thread calculation across the first 30 batches. Peak queue depth was one. The sampling peak exceeded the guide's proposed 0.5 ms target. The release logs startup separately with diagnostics on. These measurements do not establish a frame-rate improvement or a worst-case bound for a heavily modded game.

### Campaign checks

In a fresh Java 17 game, the Intel page listed all eight companies. Buying 100 APC at 100.50 cr plus 25.13 cr brokerage and holding through the March close produced an 82.90 cr dividend in this campaign. After save and reload, selling ten at 104.03 cr returned 1,037.69 cr after fees. The portfolio showed a 30.18 cr realized gain, 90 shares left and 9,067.62 cr of remaining cost. These values matched the saved book. Prices and payouts depend on the campaign.

The live checks used 1280×720 and 1680×1050 windows during development. They exposed and helped correct overlapping controls and a mismatch between cargo quantities and economic shortage levels. The archive was extracted into a separate profile and all seven packaged files were checked against the build inputs by SHA-256.

A separate Java 17 test loaded a copy of an existing vanilla campaign using the packaged release. Exactly one exchange appeared with eight listings. Buying 100 APC cost 10,075.13 cr. After a quicksave and two quickloads the player still had 100 shares and 39,924.87 cr. Selling the entire position at 99.50 cr with a 24.88 cr fee returned 9,925.12 cr. The realized loss was 150.01 cr and the ending balance was 49,849.99 cr.

### Java 28 campaign

The release ran in an isolated profile using Temurin 28-beta+29, Mikohime libraries, Fast Rendering 1.1, Shenandoah and no Java preview features. No changes to the installed launcher parameters were needed.

1. Loaded a test save, selected KZM from the overview table and purchased 100 shares for 16,120.20 cr including commission. Saved and reloaded before advancing the campaign.
2. Crossed the month boundary and received one 103.07 cr dividend. The reported pool was 77,307.43 cr for 75,000 outstanding shares.
3. Reserved all ten rights for the precision tool line at 166.82 cr each. Fleet credits fell from 45,499.07 to 43,830.87. Saved and reloaded again. The book contained the original 100 shares, 103.07 cr in dividends and ten subscriptions.
4. Loaded the earlier Java 17 test save in the same Java 28 session. The APC portfolio still showed 90 shares, a 30.18 cr realized gain and 82.90 cr in dividends.

Earlier custom Java 28 launches with `--enable-preview` failed during campaign loading. Symptoms included a native JVM crash in fleet AI and a missing duration in the base game's Analyze Entity mission. The latter also occurred on a fresh campaign with zero mods enabled. The successful launch more closely followed the installed Mikohime preset, including omitting the preview option. Several launch parameters changed together, so the exact cause was not isolated.

The tests do not cover the full installed third-party mod list or a dedicated Nexerelin profile. The company model reads market ownership through the base API. Colony charters, construction, and board policy have automated scenario coverage. They have no authority to build or replace vanilla industries.
