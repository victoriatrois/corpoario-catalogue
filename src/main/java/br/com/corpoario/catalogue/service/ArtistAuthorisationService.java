package br.com.corpoario.catalogue.service;

import java.net.SocketTimeoutException;
import java.util.concurrent.TimeoutException;

import org.eclipse.microprofile.rest.client.inject.RestClient;
import org.jboss.logging.Logger;

import br.com.corpoario.catalogue.client.UsersClient;
import br.com.corpoario.catalogue.exception.PublicationDeniedException;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.ProcessingException;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;

@ApplicationScoped
public class ArtistAuthorisationService {
    private static final Logger LOG = Logger.getLogger(ArtistAuthorisationService.class);
    private static final int ARTIST_CONFIRMED = Response.Status.NO_CONTENT.getStatusCode();

    @Inject
    @RestClient
    UsersClient users;

    /**
     * Publication is allowed only when Users answers 204; any other outcome denies it.
     * Only outcomes are logged, never the token.
     */
    public void requireActiveArtist(String bearerToken) {
        int status;

        try (Response response = users.verifyArtist("Bearer " + bearerToken)) {
            status = response.getStatus();
        } catch (WebApplicationException exception) {
            status = exception.getResponse().getStatus();
        } catch (ProcessingException exception) {
            throw failedCall(exception);
        }

        if (status == ARTIST_CONFIRMED) {
            return;
        }

        throw switch (status) {
            case 401 -> {
                LOG.warn("Users rejected a token that Catalogue accepted; check the public key and the clocks");
                yield new PublicationDeniedException(401, "Unauthorized",
                    "The credential was not accepted by the Users service");
            }
            case 403 -> new PublicationDeniedException(403, "Forbidden",
                "The account is not allowed to publish collages");
            default -> {
                LOG.warnf("Users answered an unexpected status: %d", status);
                yield unavailable();
            }
        };
    }

    private static PublicationDeniedException failedCall(ProcessingException exception) {
        if (isReadTimeout(exception)) {
            LOG.warn("Users did not answer within the read timeout");
            return new PublicationDeniedException(504, "Gateway timeout",
                "The Users service did not answer in time. Try again later");
        }

        LOG.warnf("Could not reach Users: %s", rootCause(exception).getClass().getSimpleName());
        return unavailable();
    }

    private static Throwable rootCause(Throwable exception) {
        Throwable cause = exception;
        while (cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause;
    }

    private static boolean isReadTimeout(Throwable exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof TimeoutException || cause instanceof SocketTimeoutException) {
                return true;
            }
        }
        return false;
    }

    private static PublicationDeniedException unavailable() {
        return new PublicationDeniedException(503, "Service unavailable",
            "The Users service could not confirm the account. Try again later");
    }
}
