@import java.util.List
@import java.util.Map
@import java.util.Set
@import uk.anbu.devnotes.markdown.code.databasemetadata.SchemaDiff

@param String tableName
@param String where
@param String status
@param int matched
@param List<SchemaDiff.Change> changes
@param Map<String, String> undocumented
@param Set<String> ghosts
@param String undocumentedYaml

<div class="db-meta-diff-result" data-status="${status}">
    <div class="db-meta-diff-title">DB check: ${tableName} against ${where}</div>
    <div class="db-meta-diff-match">✅ ${matched} column(s) match</div>

    @if(!changes.isEmpty())
        <div class="db-meta-diff-changed">
            <div>≠ Difference(s) (${changes.size()}):</div>
            <ul>
                @for(SchemaDiff.Change change : changes)
                    <li>${change.column() == null ? "table" : change.column()}, ${change.field()}: page <code>${change.page() == null || change.page().isEmpty() ? "(none)" : change.page()}</code>, database <code>${change.database() == null || change.database().isEmpty() ? "(none)" : change.database()}</code></li>
                @endfor
            </ul>
        </div>
    @endif

    @if(!undocumented.isEmpty())
        <div class="db-meta-diff-undocumented">
            <div class="db-meta-diff-undocumented-header">
                <span>⚠️ Undocumented DB column(s) (${undocumented.size()})</span>
                <button class="db-meta-copy-btn"
                        data-yaml="${undocumentedYaml}">
                    📋 Copy YAML
                </button>
            </div>
            <ul>
                @for(Map.Entry<String, String> col : undocumented.entrySet())
                    <li>${col.getKey()}&nbsp;&nbsp;[${col.getValue()}]</li>
                @endfor
            </ul>
        </div>
    @endif

    @if(!ghosts.isEmpty())
        <div class="db-meta-diff-ghost">
            <div>🚫 Documented column(s) not found in DB (${ghosts.size()}):</div>
            <ul>
                @for(String col : ghosts)
                    <li>${col}</li>
                @endfor
            </ul>
        </div>
    @endif
</div>
<script src="/js/copy-yaml.js"></script>
