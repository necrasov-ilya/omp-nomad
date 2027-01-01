package dev.nksv.omp

import androidx.compose.runtime.snapshots.Snapshot
import org.junit.rules.ExternalResource

// With a paused looper, writes from the previous Activity's teardown can
// still be pending before the next Compose rule installs its observers.
// Dispatch these writes outside the rule, without changing idle timeouts.
internal class PausedSnapshotRule:ExternalResource(){
 override fun before()=Snapshot.sendApplyNotifications()
 override fun after()=Snapshot.sendApplyNotifications()
}
