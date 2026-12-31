// A token sent to /go would be part of an address, and so stay in the browser's history.
document.addEventListener('submit', event => {
    const form = event.target;
    if (form.getAttribute('action') !== '/go') {
        return;
    }
    const input = form.elements.q;
    if (/^\s*bearer\s|eyJ[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\./i.test(input.value)) {
        event.preventDefault();
        input.value = '';
        window.location.assign('/tools/jwt');
    }
});
