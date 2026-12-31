document.getElementById('add-command').addEventListener('click', () => {
    document.getElementById('commands').append(document.getElementById('new-command').content.cloneNode(true));
});
document.getElementById('reset-commands').addEventListener('submit', event => {
    if (!confirm('Replace your commands with the standard ones?')) event.preventDefault();
});
