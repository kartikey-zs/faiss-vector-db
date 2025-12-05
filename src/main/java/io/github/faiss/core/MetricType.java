package io.github.faiss.core;

/**
 * Distance metric types supported by FAISS.
 */
public enum MetricType {
    /**
     * L2 (Euclidean) distance: ||a - b||^2
     */
    L2(0),

    /**
     * Inner product: <a, b>
     * Note: FAISS computes -<a,b> for maximum inner product search
     */
    INNER_PRODUCT(1),

    /**
     * L1 (Manhattan) distance: sum(|a - b|)
     */
    L1(2),

    /**
     * Linf (Chebyshev) distance: max(|a - b|)
     */
    LINF(3),

    /**
     * Canberra distance
     */
    CANBERRA(20),

    /**
     * Bray-Curtis distance
     */
    BRAY_CURTIS(21),

    /**
     * Jensen-Shannon divergence
     */
    JENSEN_SHANNON(22);

    private final int value;

    MetricType(int value) {
        this.value = value;
    }

    public int getValue() {
        return value;
    }

    public static MetricType fromValue(int value) {
        for (MetricType type : values()) {
            if (type.value == value) {
                return type;
            }
        }
        throw new IllegalArgumentException("Unknown metric type: " + value);
    }
}
