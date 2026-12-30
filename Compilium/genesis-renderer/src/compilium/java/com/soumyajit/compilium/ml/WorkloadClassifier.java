package com.soumyajit.compilium.ml;

/**
 * Side-safe, zero-allocation workload classification contract for CAML.
 */
public interface WorkloadClassifier {
    /**
     * Classifies the current workload observation without heap allocation.
     *
     * @param features           raw client feature vector
     * @param normalizedFeatures z-score normalized feature array (length >= CLIENT_FEATURE_COUNT)
     * @param targetBudgetMs     frame/tick target budget in milliseconds
     * @param probsOut           optional reusable array of length {@link WorkloadCategory#COUNT}
     * @return predicted {@link WorkloadCategory}
     */
    WorkloadCategory classify(
            FeatureVector features,
            double[] normalizedFeatures,
            double targetBudgetMs,
            double[] probsOut
    );

    /**
     * Returns confidence in [0, 1] of the most recent classification.
     */
    double getLastConfidence();

    /**
     * Resets classifier state.
     */
    void reset();

    /**
     * Conservative heap memory footprint estimate in bytes.
     */
    long estimatedMemoryBytes();
}
