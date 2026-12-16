package kr.bbm.foldflow;

import android.app.job.JobParameters;
import android.app.job.JobService;

/** One persistent job for the earliest deadline, independent of SIM and automation scheduling. */
public final class TrashJob extends JobService {
    @Override public boolean onStartJob(JobParameters job) {
        Automations.IO.execute(() -> {
            var trash = new TrashStore(this);
            try { trash.purgeExpired(); }
            finally {
                jobFinished(job,false);
                trash.schedule();
            }
        });
        return true;
    }
    @Override public boolean onStopJob(JobParameters job) { return true; }
}
