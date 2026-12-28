package uk.anbu.devnotes.filter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.Locale;

/**
 * Stops other websites from using the app through the user's own browser, whose requests come from
 * this machine and so pass {@link IpWhitelistFilter}.
 */
@Component
@Slf4j
public class LocalOriginFilter extends OncePerRequestFilter {

    private final List<String> allowedHosts;

    public LocalOriginFilter(@Value("${devnotes.allowedHosts:localhost,127.0.0.1,[::1]}") List<String> allowedHosts) {
        this.allowedHosts = allowedHosts.stream().map(host -> host.trim().toLowerCase(Locale.ROOT)).toList();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        if (isAllowed(request)) {
            chain.doFilter(request, response);
        } else {
            log.warn("Blocked {} {} (Host: {}, Origin: {})", request.getMethod(), request.getRequestURI(),
                    request.getHeader("Host"), request.getHeader("Origin"));
            response.sendError(HttpServletResponse.SC_FORBIDDEN);
        }
    }

    private boolean isAllowed(HttpServletRequest request) {
        // a name other than ours means a website has pointed its own domain at this machine
        var host = request.getHeader("Host");
        if (host != null && !allowedHosts.contains(host.toLowerCase(Locale.ROOT).replaceFirst(":\\d+$", ""))) {
            return false;
        }

        // browsers send Origin with cross-origin requests and with anything that changes data
        var origin = request.getHeader("Origin");
        if (origin != null && !origin.equalsIgnoreCase(request.getScheme() + "://" + host)) {
            return false;
        }

        // Sec-Fetch-Site also covers requests without Origin, such as an image tag on another site
        var site = request.getHeader("Sec-Fetch-Site");
        if (site == null || "same-origin".equals(site) || "none".equals(site)) {
            return true;
        }
        // following a link to a page is fine, except to the URLs that run commands
        return "GET".equals(request.getMethod())
                && "navigate".equals(request.getHeader("Sec-Fetch-Mode"))
                && "document".equals(request.getHeader("Sec-Fetch-Dest"))
                && !"/go".equals(request.getRequestURI())
                && !request.getRequestURI().startsWith("/awesome-bar/command");
    }
}
