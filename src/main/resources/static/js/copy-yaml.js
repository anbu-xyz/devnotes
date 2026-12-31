document.querySelectorAll('.db-meta-copy-btn').forEach(button => {
    // assigned, not added: htmx runs this file again each time a check is shown
    button.onclick = () => {
        const label = button.textContent;
        const show = message => {
            button.textContent = message;
            setTimeout(() => button.textContent = label, 1500);
        };
        navigator.clipboard.writeText(button.dataset.yaml)
            .then(() => show('✅ Copied!'))
            .catch(() => show('❌ Failed'));
    };
});
