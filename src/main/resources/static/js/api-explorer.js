// Calls made from here act on the real docs, so those that change something are confirmed first.
(() => {
    // sent as POST, but only read
    const READING_POSTS = ['/api/v1/data-pages/results', '/api/v1/data-pages/markdown'];

    function confirmChanges(request) {
        const method = (request.method || 'GET').toUpperCase();
        const address = new URL(request.url, window.location.origin);
        const reads = method === 'GET' || (method === 'POST' && READING_POSTS.includes(address.pathname));
        if (!reads && !window.confirm(`This changes your data:\n\n${method} ${address.pathname}${address.search}\n\nSend it?`)) {
            // shown where the response would be
            return Promise.reject(new Error('Cancelled, nothing was sent'));
        }
        return request;
    }

    // Swagger UI cannot draw the outcome of a call that was stopped before it was sent, so give it the request
    const showUnsentCalls = () => ({
        statePlugins: {
            spec: {
                wrapActions: {
                    setResponse: (original, system) => (path, method, response) => {
                        if (response.error && !system.specSelectors.mutatedRequestFor(path, method)) {
                            system.specActions.setMutatedRequest(path, method, {url: path, method});
                        }
                        return original(path, method, response);
                    }
                }
            }
        }
    });

    SwaggerUIBundle({
        plugins: [showUnsentCalls],
        url: '/v3/api-docs',
        dom_id: '#api-explorer',
        deepLinking: true,
        // the online validator would be sent the address of the spec
        validatorUrl: null,
        requestInterceptor: confirmChanges
    });
})();
