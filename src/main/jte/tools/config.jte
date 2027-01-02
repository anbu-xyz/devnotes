@import uk.anbu.devnotes.service.ConfigService.DataSourceConfig
@import java.util.Map

@param String markdownDirectory
@param String sshKeyFile
@param Map<String, DataSourceConfig> dataSources
@param Integer sqlMaxRows
@param String chromeDriverLocation
@param Boolean encryptionKeySet

<!DOCTYPE html>
<html>
<head>
    <meta charset="utf-8">
    <link rel="stylesheet" type="text/css" href="/css/style.css">
    <link rel="stylesheet" href="/generated/css/font-awesome.min.css">
    <script defer src="/generated/js/alpine.min.js"></script>
    <title>Configuration</title>
</head>
<body x-data="{ openSources: {}, deleted: {}, showAddForm: false, newName: '' }">
<h1>Configuration</h1>

@if(!encryptionKeySet)
<div class="warning-banner">
    <i class="fas fa-lock-open"></i>
    Datasource passwords are stored in plain text.
    <a href="/config/encryption-key">Activate encryption</a> to protect them.
</div>
@else
<div class="encryption-status encryption-status-active" style="margin-bottom:1rem;">
    <i class="fas fa-lock"></i> Passwords are encrypted on disk.
    <a href="/config/encryption-key/change" style="margin-left:0.5rem;">Change passphrase</a>
</div>
@endif

<form action="/config" method="post" class="config-form">

    <div class="config-section">
        <h2>General Settings</h2>

        <div class="form-group">
            <label for="markdownDirectory">Markdown Directory:</label>
            <input type="text" id="markdownDirectory" value="${markdownDirectory}"
                   class="config-input config-readonly" readonly>
        </div>

        <div class="form-group">
            <label for="sshKeyFile">SSH Key File:</label>
            <input type="text" id="sshKeyFile" value="${sshKeyFile}"
                   class="config-input config-readonly" readonly>
        </div>

        <div class="form-group">
            <label for="chromeDriverLocation">Chrome Driver Location:</label>
            <input type="text" id="chromeDriverLocation" name="chromeDriverLocation"
                   value="${chromeDriverLocation}" class="config-input">
        </div>

        <div class="form-group">
            <label for="sqlMaxRows">Max SQL Result Rows:</label>
            <input type="number" id="sqlMaxRows" name="sqlMaxRows"
                   value="${sqlMaxRows}" class="config-input">
        </div>
    </div>

    <div class="config-section">
        <h2>Database Configurations</h2>

        <datalist id="datasource-types">
            @for(String type : dataSources.values().stream().map(DataSourceConfig::type).filter(java.util.Objects::nonNull).distinct().sorted().toList())
                <option value="${type}"></option>
            @endfor
        </datalist>

        @for(var entry : dataSources.entrySet())
            <div class="datasource-card" data-name="${entry.getKey()}" x-data="{ name: $el.dataset.name }"
                 x-show="!deleted[name]">
                <input type="hidden" name="delete_datasource" value="${entry.getKey()}"
                       :disabled="!deleted[name]">
                <div class="datasource-card-header"
                     :class="{ 'datasource-card-header-open': openSources[name] }"
                     @click="openSources[name] = !openSources[name]">
                    <span class="datasource-card-name">${entry.getKey()}</span>
                    <div class="datasource-card-actions">
                        <button type="button" class="btn-blue-glow"
                                title="Delete datasource"
                                @click.stop="if(confirm('Delete datasource ' + name + '?')) deleted[name] = true">
                            <i class="fas fa-trash"></i>
                        </button>
                        <i class="fas" :class="openSources[name] ? 'fa-chevron-up' : 'fa-chevron-down'"></i>
                    </div>
                </div>
                <div class="datasource-card-body" x-show="openSources[name]" x-cloak>
                    <div class="form-group">
                        <label for="${entry.getKey()}-url">URL:</label>
                        <input type="text" id="${entry.getKey()}-url"
                               name="datasources[${entry.getKey()}].url"
                               value="${entry.getValue().url()}" class="config-input"
                               :disabled="deleted[name]">
                    </div>
                    <div class="form-group">
                        <label for="${entry.getKey()}-username">Username:</label>
                        <input type="text" id="${entry.getKey()}-username"
                               name="datasources[${entry.getKey()}].username"
                               value="${entry.getValue().username()}" class="config-input"
                               :disabled="deleted[name]">
                    </div>
                    <div class="form-group">
                        <label for="${entry.getKey()}-password">Password:</label>
                        <input type="password" id="${entry.getKey()}-password"
                               name="datasources[${entry.getKey()}].password"
                               value="********" class="config-input"
                               :disabled="deleted[name]">
                    </div>
                    <div class="form-group">
                        <label for="${entry.getKey()}-read-only">Read only:</label>
                        <input type="checkbox" id="${entry.getKey()}-read-only"
                               name="datasources[${entry.getKey()}].readOnly"
                               value="true" checked="${entry.getValue().readOnly()}"
                               :disabled="deleted[name]">
                        <input type="hidden" name="datasources[${entry.getKey()}].readOnly" value="false"
                               :disabled="deleted[name]">
                    </div>
                    <div class="form-group">
                        <label for="${entry.getKey()}-type">Type:</label>
                        <input type="text" id="${entry.getKey()}-type"
                               name="datasources[${entry.getKey()}].type"
                               value="${entry.getValue().type()}" class="config-input" list="datasource-types"
                               placeholder="Optional. Datasources of one type can be compared"
                               :disabled="deleted[name]">
                    </div>
                    <div class="form-group">
                        <label for="${entry.getKey()}-schema">Schema:</label>
                        <input type="text" id="${entry.getKey()}-schema"
                               name="datasources[${entry.getKey()}].schema"
                               value="${entry.getValue().schema()}" class="config-input"
                               placeholder="Optional. The exact schema name, used when checking tables"
                               :disabled="deleted[name]">
                    </div>
                </div>
            </div>
        @endfor

        <div class="datasource-card" x-show="showAddForm" x-cloak>
            <div class="datasource-card-header datasource-card-header-open">
                <span class="datasource-card-name"
                      x-text="newName ? newName : 'New Datasource'"></span>
            </div>
            <div class="datasource-card-body">
                <div class="form-group">
                    <label>Datasource Name:</label>
                    <input type="text" x-model="newName" class="config-input"
                           placeholder="e.g. myDatabase">
                </div>
                <div class="form-group">
                    <label :for="newName + '-new-url'">URL:</label>
                    <input type="text" :id="newName + '-new-url'"
                           :name="newName ? 'datasources[' + newName + '].url' : ''"
                           class="config-input" :disabled="!newName">
                </div>
                <div class="form-group">
                    <label :for="newName + '-new-username'">Username:</label>
                    <input type="text" :id="newName + '-new-username'"
                           :name="newName ? 'datasources[' + newName + '].username' : ''"
                           class="config-input" :disabled="!newName">
                </div>
                <div class="form-group">
                    <label :for="newName + '-new-password'">Password:</label>
                    <input type="password" :id="newName + '-new-password'"
                           :name="newName ? 'datasources[' + newName + '].password' : ''"
                           class="config-input" :disabled="!newName">
                </div>
                <div class="form-group">
                    <label :for="newName + '-new-read-only'">Read only:</label>
                    <input type="checkbox" :id="newName + '-new-read-only'"
                           :name="newName ? 'datasources[' + newName + '].readOnly' : ''"
                           value="true" checked :disabled="!newName">
                    <input type="hidden" :name="newName ? 'datasources[' + newName + '].readOnly' : ''"
                           value="false" :disabled="!newName">
                </div>
                <div class="form-group">
                    <label :for="newName + '-new-type'">Type:</label>
                    <input type="text" :id="newName + '-new-type'"
                           :name="newName ? 'datasources[' + newName + '].type' : ''"
                           class="config-input" list="datasource-types" :disabled="!newName">
                </div>
                <div class="form-group">
                    <label :for="newName + '-new-schema'">Schema:</label>
                    <input type="text" :id="newName + '-new-schema'"
                           :name="newName ? 'datasources[' + newName + '].schema' : ''"
                           class="config-input" :disabled="!newName">
                </div>
            </div>
        </div>
    </div>

    <div class="form-actions">
        <button type="submit" class="btn-blue-glow">
            <i class="fas fa-save"></i>Save &amp; Reload
        </button>
        <button type="button" class="btn-blue-glow"
                @click="showAddForm = !showAddForm; if(!showAddForm) newName = ''">
            <i class="fas fa-plus"></i>Add Datasource
        </button>
        <a href="/" class="btn-blue-glow">
            <i class="fas fa-home"></i>Home
        </a>
    </div>

</form>
</body>
</html>