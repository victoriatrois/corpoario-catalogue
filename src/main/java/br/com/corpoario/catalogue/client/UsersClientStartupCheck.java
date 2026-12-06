package br.com.corpoario.catalogue.client;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

import io.quarkus.runtime.StartupEvent;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

/**
 * The REST Client is created lazily, so a missing address would otherwise only show up
 * as a 500 on the first publication. Injecting the value here aborts startup instead.
 */
@ApplicationScoped
public class UsersClientStartupCheck {
    private static final Logger LOG = Logger.getLogger(UsersClientStartupCheck.class);

    void onStart(@Observes StartupEvent event,
            @ConfigProperty(name = "quarkus.rest-client.users.url") String usersUrl) {
        LOG.infof("Publishing collages is authorised by the Users service at %s", usersUrl);
    }
}
