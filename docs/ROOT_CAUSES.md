# Root causes still to fix

Work orders for a Claude session in this repository. A review on 2027-01-01 looked for commits that work around a problem instead of fixing its cause. Delete a section in the commit that settles it, and this file with the last one.

**All of this was found by reading the code.** Nothing was reproduced, and no tests were run. For each section, check that the code is still as described, show the problem with a failing test, and agree the plan with the owner before building. Most commits here are by other models and weren't reviewed.

## 3. Is `docs/for-jewelcase` settled?

That folder holds fixes Jewelcase needed on 2026-12-23. Since then Jewelcase has commits for at least points 1, 5, 6 and 9 (55cae64, 942724b, 0643705, bb77847). Compare the other points. Its README says to delete the folder when all are settled; `CLAUDE.md` and `rust/UPSTREAM.md` name it.
