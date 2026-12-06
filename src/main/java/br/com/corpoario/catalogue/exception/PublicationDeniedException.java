package br.com.corpoario.catalogue.exception;

public class PublicationDeniedException extends RuntimeException {
    private final int status;
    private final String error;

    public PublicationDeniedException(int status, String error, String message) {
        super(message);
        this.status = status;
        this.error = error;
    }

    public int getStatus() {
        return status;
    }

    public String getError() {
        return error;
    }
}
