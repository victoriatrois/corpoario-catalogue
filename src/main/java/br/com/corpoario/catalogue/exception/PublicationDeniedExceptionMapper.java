package br.com.corpoario.catalogue.exception;

import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;

@Provider
public class PublicationDeniedExceptionMapper implements ExceptionMapper<PublicationDeniedException> {

    @Override
    public Response toResponse(PublicationDeniedException exception) {
        ErrorResponse body = new ErrorResponse(
            exception.getStatus(),
            exception.getError(),
            exception.getMessage());
        Response.ResponseBuilder response = Response.status(exception.getStatus())
            .entity(body)
            .type(MediaType.APPLICATION_JSON);

        if (exception.getStatus() == Response.Status.UNAUTHORIZED.getStatusCode()) {
            response.header(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        }

        return response.build();
    }
}
