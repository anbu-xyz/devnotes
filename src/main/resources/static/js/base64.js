// The two boxes follow each other. Everything is converted here; nothing is sent to the server.
(() => {
    const text = document.getElementById('plainText');
    const encoded = document.getElementById('encodedText');
    const error = document.getElementById('base64-error');

    function encode(value) {
        const bytes = new TextEncoder().encode(value);
        let binary = '';
        for (let i = 0; i < bytes.length; i += 0x8000) {
            binary += String.fromCharCode(...bytes.subarray(i, i + 0x8000));
        }
        return btoa(binary);
    }

    // accepts line breaks, missing padding and the URL-safe alphabet
    function decode(value) {
        const plain = value.replace(/\s+/g, '').replace(/-/g, '+').replace(/_/g, '/').replace(/={1,2}$/, '');
        if (!/^[A-Za-z0-9+/]*$/.test(plain) || plain.length % 4 === 1) {
            throw new Error('This is not valid Base64.');
        }
        const binary = atob(plain + '='.repeat((4 - plain.length % 4) % 4));
        const bytes = Uint8Array.from(binary, c => c.charCodeAt(0));
        try {
            return new TextDecoder('utf-8', {fatal: true, ignoreBOM: true}).decode(bytes);
        } catch (e) {
            throw new Error('The decoded bytes are not text.');
        }
    }

    function fromText() {
        encoded.value = encode(text.value);
        error.textContent = '';
    }

    function fromEncoded() {
        try {
            text.value = decode(encoded.value);
            error.textContent = '';
        } catch (e) {
            text.value = '';
            error.textContent = e.message;
        }
    }

    text.addEventListener('input', fromText);
    encoded.addEventListener('input', fromEncoded);

    const given = new URLSearchParams(window.location.search);
    if (given.has('text')) {
        text.value = given.get('text');
        fromText();
    } else if (given.has('encoded')) {
        encoded.value = given.get('encoded');
        fromEncoded();
    }
})();
