package io.github.faiss.core;

/**
 * Exception thrown when FAISS operations fail.
 */
public class FaissException extends RuntimeException {

    public FaissException(String message) {
        super(message);
    }

    public FaissException(String message, Throwable cause) {
        super(message, cause);
    }

    public FaissException(Throwable cause) {
        super(cause);
    }

    /**
     * Exception thrown when native library fails to load.
     */
    public static class LibraryLoadException extends FaissException {
        public LibraryLoadException(String message) {
            super(message);
        }

        public LibraryLoadException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /**
     * Exception thrown when index operations fail.
     */
    public static class IndexException extends FaissException {
        public IndexException(String message) {
            super(message);
        }

        public IndexException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /**
     * Exception thrown when dimension mismatch occurs.
     */
    public static class DimensionException extends FaissException {
        public DimensionException(String message) {
            super(message);
        }
    }

    /**
     * Exception thrown when index is not trained.
     */
    public static class NotTrainedException extends FaissException {
        public NotTrainedException(String message) {
            super(message);
        }
    }
}
