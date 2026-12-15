# R582 compression contract repair

R581 CI stopped at the stale R553 source assertion for obsolete boolean verification labels. The test now verifies both throwing decoder calls before atomic publication, exact SHA validation and all three size thresholds. No weakening of original-content or cancellation checks. R579 failed the previous JVM cancellation test; R580 runs were cancelled. R582 is the cumulative verification candidate.
