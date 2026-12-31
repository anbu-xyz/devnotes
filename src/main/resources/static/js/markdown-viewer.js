(function () {
    const picker = document.querySelector('.mermaid-theme-picker');
    if (picker) {
        picker.addEventListener('change', () => window.setMermaidTheme && window.setMermaidTheme(picker.value));
    }

    document.querySelectorAll('.mermaid').forEach(el => {
        el.dataset.source = el.textContent;
    });
    if (window.mermaid) {
        window.mermaid.run({
            querySelector: '.mermaid'
        });
        document.querySelectorAll('.mermaid').forEach(el => { el.style.display = 'block'; });
    }
    document.querySelectorAll('.mermaid-theme-picker').forEach(sel => {
        sel.value = window._mermaidTheme || localStorage.getItem('mermaidTheme') || 'dark';
    });
    (function() {
        const count = Number(document.getElementById('md-file-path').dataset.cacheFileCount);
        if (!count) return;
        const statusBar = document.querySelector('#status-bar');
        if (statusBar) {
            const badge = document.createElement('button');
            badge.className = 'cache-files-badge';
            badge.title = `This page has ${count} cached output file${count === 1 ? '' : 's'} - click to clear`;
            badge.innerHTML = '<i class="fas fa-database"></i>\u00a0' + count;
            badge.addEventListener('click', function(e) {
                e.preventDefault();
                document.getElementById('cache-clear-dialog').showModal();
            });
            statusBar.appendChild(badge);
        }
        document.getElementById('clearCacheConfirm').addEventListener('click', async function() {
            document.getElementById('cache-clear-dialog').close();
            const mdFile = document.getElementById('md-file-path').textContent;
            await fetch('/markdown/clear-cache?' + new URLSearchParams({ filename: mdFile }), { method: 'POST' });
            htmx.trigger('#hiddenViewButton', 'click');
        });
        document.getElementById('clearCacheCancel').addEventListener('click', function() {
            document.getElementById('cache-clear-dialog').close();
        });
    })();

    // Show Block IDs toggle
    (function() {
        const checkbox = document.getElementById('show-block-ids-checkbox');
        if (!checkbox) return;

        checkbox.addEventListener('change', function() {
            document.body.classList.toggle('show-block-ids', this.checked);
            localStorage.setItem('showBlockIds', this.checked ? '1' : '0');
        });

        // Restore checkbox state from localStorage
        if (localStorage.getItem('showBlockIds') === '1') {
            checkbox.checked = true;
            document.body.classList.add('show-block-ids');
        }
    })();
})();
