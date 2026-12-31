# Sector Exchange release notes

## 1.1.1

- Preserve outstanding economy notifications and partially sampled updates through save and reload.
- Keep regular market reads to eight listings per frame across date changes. Defer affected closes until their observations are complete.
- Settle accrued income and losses during suspensions. Close quarterly reports on schedule and show the number of days in new statements.
- Correct IPG's commodity to organics for both new and existing campaigns. Check actual local output for producers.
- Resolve ticker conflicts when loading an expanded roster. Keep existing holdings and announce any symbol changes on the Sector wire.

Earlier versions discarded some monthly data during suspensions. The upgrade cannot recover those missing amounts. It discards invalid reports longer than three months and keeps the latest identifiable statement when a running total spans multiple quarters. No historical dividends are reissued.

## 1.1.0

- Added 24 companies to bring the fixed roster to 32, including food producers, shipyards, fuel cooperatives, manufacturers and refiners.
- Added optional local listings from productive industries. Enable or stop automatic listings per campaign in Intel. The default limit is 16 additional companies.
- Split the overview, sidebar and capital projects into groups of eight. Local listings also has direct links to generated companies.
- Spread routine economy observations over multiple frames. Limited each discovery review to 12 market inspections and four new companies.
- Upgraded 1.0 saves without changing existing positions. Keep a backup before loading a previous save. Newly introduced companies begin with no historical earnings.

## 1.0.0

- Added the Intel exchange, eight fictional companies, buy and sell previews, holdings, account activity and news.
- Added daily prices, 90-close graphs, operating accounts, monthly payouts, and quarterly reports for major shareholders.
- Added rights offerings, project funding, construction, board policy and player colony charters.
- Added a single background worker, deterministic replay, synchronous fallback and saved pending settlements.
- Targets Starsector 0.98.5a-RC10. No external library mods required.
