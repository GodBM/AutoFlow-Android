package kr.bbm.foldflow;

import android.app.job.JobParameters;
import android.app.job.JobService;
import java.util.concurrent.Future;

public final class SimCheckJob extends JobService {
    private Future<?> work;

    @Override public boolean onStartJob(JobParameters params) {
        if (!new Automations(this).enabled()) return false;
        work = Automations.IO.submit(() -> {
            try {
                if (!Thread.currentThread().isInterrupted()) new Automations(this).tick();
            } finally {
                jobFinished(params, false);
            }
        });
        return true;
    }

    @Override public boolean onStopJob(JobParameters params) {
        if (work != null) work.cancel(true);
        return new Automations(this).enabled();
    }
}
