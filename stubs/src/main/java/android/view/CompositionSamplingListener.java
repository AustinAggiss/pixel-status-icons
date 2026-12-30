package android.view;

import java.util.concurrent.Executor;

/** Signature of the hidden framework class. Only the shell process loads it. */
public abstract class CompositionSamplingListener {
    public CompositionSamplingListener(Executor executor) {}

    public void destroy() {}

    public abstract void onSampleCollected(float medianLuma);
}
