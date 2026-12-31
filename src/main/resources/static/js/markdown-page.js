if (document.body.dataset.editMode === 'true') {
    document.addEventListener('DOMContentLoaded', async function() {
        const acquired = await acquireEditLock();
        if (!acquired) {
            // Another session holds the lock - revert to view mode
            const body = document.querySelector('[x-data]');
            if (body && body._x_dataStack && body._x_dataStack[0]) {
                body._x_dataStack[0].editMode = false;
            }
            setEditModeUrl(false);
            document.getElementById('edit-lock-dialog').showModal();
            htmx.trigger('#hiddenViewButton', 'click');
        } else {
            htmx.trigger('#hiddenEditButton', 'click');
        }
    });
} else {
    document.addEventListener('DOMContentLoaded', function() {
        htmx.trigger('#hiddenViewButton', 'click');
    });
}

document.getElementById('edit-lock-force').addEventListener('click', () => {
    document.getElementById('edit-lock-dialog').close();
    openEditModeForce();
});
document.getElementById('edit-lock-cancel').addEventListener('click', () => {
    document.getElementById('edit-lock-dialog').close();
});
