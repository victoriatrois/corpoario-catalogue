package br.com.corpoario.catalogue.client;

import org.eclipse.microprofile.rest.client.inject.RegisterRestClient;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.Response;

@RegisterRestClient(configKey = "users")
@Path("/internal/artist-authorisation")
public interface UsersClient {

    @GET
    Response verifyArtist(@HeaderParam("Authorization") String authorization);
}
