var sysNetFileSysDetUrl;
var sysNetfileSysDetAuthPasswd;

var fileSystemsArray;

function loadNetFileSystemsList() {
    $('#mainArea').empty();

    var jqxhr = $.get('/system/netfilesystem/ajax/view');
    
    jqxhr.done(function (resp) {
        $('#mainArea').html(resp);
        loadNetFileSystems();
    });
    
    jqxhr.fail(function () {
         RS.ajaxFailed(RS.msg("legacyjs.system.netFileSystem.gettingFileSystemsPageAction"), false, jqxhr);
    });
}

function loadNetFileSystems() {
    
    var jqxhr = $.get('/system/netfilesystem/ajax/list');
    
    jqxhr.done(function(result) {
        fileSystemsArray = result;
        setFileSystemClientTypeLabels();
        showAllFileSystemsTable();
    });
    
    jqxhr.fail(function () {
         RS.ajaxFailed(RS.msg("legacyjs.system.netFileSystem.retrievingFileSystemsAction"), false, jqxhr);
    });
}

function setFileSystemClientTypeLabels() {

    $.each(fileSystemsArray, function(i, fs) {
        if (fs.clientType === 'SAMBA') {
            fs.clientTypeLabel = 'SMBv1';
        } else if (fs.clientType === 'SMBJ') {
            fs.clientTypeLabel = 'SMBv2/3';
        } else {
            fs.clientTypeLabel = fs.clientType;
        }
    });
}

function showAllFileSystemsTable() {

    var noFileSystems = fileSystemsArray.length === 0;
    $('#noFileSystemsMessage').toggle(noFileSystems);
    $('#allFileSystems').toggle(!noFileSystems);
    $('#allFileSystemsTableBody').empty();
    
    var fileSystemRowTemplate = $('#fileSystemRowTemplate table tbody').html();
    $.each(fileSystemsArray, function(i, fs) {
        var fileSystemRowHtml = Mustache.render(fileSystemRowTemplate, {fileSystem: fs});
        $('#allFileSystemsTableBody').append(fileSystemRowHtml);
    });
}

function showFileSystemDetails() {
    var id = $(this).data('id');
    var fileSystem = getFileSystemFromArray(id);
    displayFileSystemDetailsDiv(fileSystem);
}

function getFileSystemFromArray(fileSystemId) {
    for (var i = 0; i < fileSystemsArray.length; i++) {
        if (fileSystemsArray[i].id === fileSystemId) {
            return fileSystemsArray[i];
        }
    }
}

function deleteFileSystem() {
    var id = $(this).data('id'),
        name = $(this).data('name');
    
    apprise(
        "<div style='line-height:1.3em'>" + RS.msg("legacyjs.system.netFileSystem.confirmDeleteFileSystem", name) + "</div>",
        {   confirm : true, textOk : RS.msg("legacyjs.system.common.delete") },
        function(r) {
            RS.blockPage(RS.msg("legacyjs.system.netFileSystem.deleting"));
            var jqxhr = $.post("/system/netfilesystem/delete", { fileSystemId : id });
            jqxhr.done(function(result) {
                if (result) {
                    $().toastmessage('showSuccessToast', RS.msg("legacyjs.system.netFileSystem.fileSystemDeleted"));
                } else {
                    explainBlockedDeletion(getFileSystemFromArray(id), name);
                }
                
                loadNetFileSystemsList();
            });
            jqxhr.fail(function() {
                RS.ajaxFailed(RS.msg("legacyjs.system.common.delete"), true, jqxhr);
            });
            jqxhr.always(function () {
                RS.unblockPage();
           });
        }
    );
    RS.focusAppriseDialog();
}

// Filestores are only soft-deleted, so links in documents still resolve through them;
// a file system with any filestore therefore can't be deleted, only disabled. Disable sends
// only the id, so settings another sysadmin saved since the list loaded are kept.
function explainBlockedDeletion(fileSystem, name) {
    var message = RS.msg("legacyjs.system.netFileSystem.fileSystemDeleteFailed", RS.escapeHtml(name));
    if (!fileSystem || fileSystem.disabled) {
        apprise(message);
        RS.focusAppriseDialog();
        return;
    }
    apprise(
        message + "<br><br>" + RS.msg("legacyjs.system.netFileSystem.disableInsteadOfDelete"),
        {
            confirm: true,
            textOk: RS.msg("legacyjs.system.netFileSystem.disableAction"),
            textCancel: RS.msg("legacyjs.common.close")
        },
        function () { disableFileSystem(fileSystem); }
    );
    RS.focusAppriseDialog();
}

function disableFileSystem(fileSystem) {
    RS.blockPage(RS.msg("legacyjs.system.common.saving"));
    var jqxhr = $.post("/system/netfilesystem/disable", { fileSystemId : fileSystem.id });
    jqxhr.done(function () {
        $().toastmessage('showSuccessToast', RS.msg("legacyjs.system.netFileSystem.fileSystemDisabled"));
        loadNetFileSystemsList();
    });
    jqxhr.fail(function () {
        RS.ajaxFailed(RS.msg("legacyjs.system.netFileSystem.disablingFileSystemAction"), false, jqxhr);
        // another sysadmin may have deleted it meanwhile
        loadNetFileSystemsList();
    });
    jqxhr.always(function () {
        RS.unblockPage();
    });
}

function addNewFileSystem() {
    displayFileSystemDetailsDiv({});
}
function fileSystemRequiresUserDirs(fileSystem) {
    return fileSystem.clientOptions.includes("USER_DIRS_REQUIRED=true");
}
function displayFileSystemDetailsDiv(fileSystem) {
 
    $('#fileSystemDetails').show();
    var isExistingFileSystem = !!fileSystem.id;
    
    $('#fileSystemDetailsHeader').toggle(isExistingFileSystem);
    $('#fileSystemAddingHeader').toggle(!isExistingFileSystem);
    $('.fileSystemIdRow').toggle(isExistingFileSystem);
    
    $('#fileSystemId').empty();
    if (fileSystem.id) {
        $('#fileSystemId').html(fileSystem.id);
    } 

    var isSambaClient = isExistingFileSystem && fileSystem.clientType === 'SAMBA';
    var isSmbjClient = isExistingFileSystem && fileSystem.clientType === 'SMBJ';
    var isSftpClient = isExistingFileSystem && fileSystem.clientType === 'SFTP';
    var isIrodsClient = isExistingFileSystem && fileSystem.clientType === 'IRODS';
    var isS3AWSClient = isExistingFileSystem && fileSystem.clientType === 'S3' && fileSystem.url && fileSystem.url.startsWith('aws::');
    var isS3OtherClient = isExistingFileSystem && fileSystem.clientType === 'S3' && !isS3AWSClient;

    $('#fileSystemClientTypeSamba').prop('checked', isSambaClient || isSmbjClient);
    $('#fileSystemClientTypeSftp').prop('checked', isSftpClient);
    $('#fileSystemClientTypeIrods').prop('checked', isIrodsClient);
    $('#fileSystemClientTypeS3').prop('checked', isS3AWSClient || isS3OtherClient);
    $('#fileSystemClientTypeS3AWS').prop('checked', isS3AWSClient);
    $('#fileSystemClientTypeS3Other').prop('checked', isS3OtherClient);
    $('#fileSystemClientTypeSambaSmbj').prop('checked', !isSambaClient);
    $('#fileSystemClientTypeSambaJcifs').prop('checked', isSambaClient);
    $('#fileSystemDetailsSftpDirChoiceYes').prop('checked', isSftpClient && fileSystemRequiresUserDirs(fileSystem));
    $('#fileSystemDetailsSftpDirChoiceNo').prop('checked', isSftpClient && !fileSystemRequiresUserDirs(fileSystem));

    var clientOptions = parseClientOptions(fileSystem.clientOptions);
    // the connector is chosen when the file system is added and cannot be changed afterwards
    var isIrodsHttp = isIrodsClient && clientOptions.IRODS_CONNECTOR === 'HTTP';
    $('#fileSystemIrodsConnectorHttp').prop('checked', isIrodsHttp);
    $('#fileSystemIrodsConnectorJargon').prop('checked', !isIrodsHttp);
    $('input[name="fileSystemIrodsConnector"]').prop('disabled', isExistingFileSystem);

    refreshClientTypeRows();
	
    $('#fileSystemName').val(fileSystem.name || "");
    $('#fileSystemUrl').val(fileSystem.url || "");
    
    $('#fileSystemSambaDomain').val("");
    $('#fileSystemSambaShare').val("");
    $('#fileSystemSftpServerPublicKey').val("");
    $('#fileSystemS3Region').val("");
    $('#fileSystemS3BucketName').val("");

    if (isSambaClient) {
        $('#fileSystemSambaDomain').val(clientOptions.SAMBA_DOMAIN);
    } else if (isSmbjClient) {
        $('#fileSystemSambaDomain').val(clientOptions.SAMBA_DOMAIN);
        $('#fileSystemSambaShare').val(clientOptions.SAMBA_SHARE_NAME);
    } else if (isSftpClient) {
        $('#fileSystemSftpServerPublicKey').val(clientOptions.SFTP_SERVER_PUBLIC_KEY);
    } else if(isIrodsClient) {
        $('#fileSystemIrodsZone').val(clientOptions.IRODS_ZONE);
        $('#fileSystemIrodsHomeDir').val(clientOptions.IRODS_HOME_DIR);
        $('#fileSystemIrodsPort').val(clientOptions.IRODS_PORT);
        $('#fileSystemIrodsCsneg').val(clientOptions.IRODS_CSNEG);
    } else if (isS3AWSClient || isS3OtherClient) {
        $('#fileSystemS3Region').val(clientOptions.S3_REGION);
        $('#fileSystemS3BucketName').val(clientOptions.S3_BUCKET_NAME);
        var s3pathStyleEnabled = clientOptions.S3_PATH_STYLE_ACCESS_ENABLED === 'true';
        $('#fileSystemS3PathStyleEnabled').prop('checked', s3pathStyleEnabled);
        $('#fileSystemS3PathStyleDisabled').prop('checked', !s3pathStyleEnabled);
    }
    
    var isPasswordAuth = isExistingFileSystem && fileSystem.authType === 'PASSWORD';
    var isPubKeyAuth = isExistingFileSystem && fileSystem.authType === 'PUBKEY';
    var isNoneAuth = isExistingFileSystem && fileSystem.authType === 'NONE';
    
    $('#fileSystemAuthTypePassword').prop('checked', isPasswordAuth);
    $('#fileSystemAuthTypePubKey').prop('checked', isPubKeyAuth);
    $('#fileSystemAuthTypeNone').prop('checked', isNoneAuth);
    refreshAuthTypeRows();

    $('#fileSystemPubKeyRegistrationUrl').val("");

    if (fileSystem.clientType === 'IRODS'){
      var rows =  fileSystem.clientOptions.split('\n');
      for (var i = 0; i < rows.length; i++) {
        var currRow = rows[i];
        var currRowValue = currRow.substring(currRow.indexOf('=') + 1);
        if (currRow.indexOf('IRODS_AUTH') === 0) {
          $('#iRODSfileSystemAuthTypeNative').prop('checked', currRowValue === 'NATIVE');
          $('#iRODSfileSystemAuthTypePAM').prop('checked', currRowValue === 'PAM');
        }
      }
    }
	
    if (fileSystem.authOptions) {
        if (isPubKeyAuth) {
            var rows =  fileSystem.authOptions.split('\n');
            for (var i = 0; i < rows.length; i++) {
                var currRow = rows[i];
                var currRowValue = currRow.substring(currRow.indexOf('=') + 1);
                if (currRow.indexOf('PUBLIC_KEY_REGISTRATION_DIALOG_URL') === 0) {
                    $('#fileSystemPubKeyRegistrationUrl').val(currRowValue);
                }
            }
        }
    }

    setAllowlistFields('Read', fileSystem.readAllowlist);
    setAllowlistFields('Write', fileSystem.writeAllowlist);
    refreshAllowlistRows();

    var isEnabled = isExistingFileSystem && !fileSystem.disabled;
    var isDisabled = isExistingFileSystem && fileSystem.disabled;
    $('#fileSystemStatusEnabled').prop('checked', isEnabled);
    $('#fileSystemStatusDisabled').prop('checked', isDisabled);

    $('#fileSystemCreateButton').toggle(!isExistingFileSystem);
    $('#fileSystemUpdateButton').toggle(isExistingFileSystem);
}

function parseClientOptions(clientOptionsString) {
    var clientOptions = {};
    if (clientOptionsString) {
        $.each(clientOptionsString.split('\n'), function(i, option) {
            if (option) {
                var val = option.split('=');
                clientOptions[val[0]] = val[1];
            }
        });
    }
    return clientOptions;
}

function saveFileSystem() {

    var clientType = $('input[name=fileSystemClientType]:checked').val();
    if (clientType === 'SAMBA') {
        clientType = $('input[name=fileSystemClientTypeSamba]:checked').val();
    }

    var authOptions = "";
    var authType = $('input[name=fileSystemAuthType]:checked').val();
    if (authType === 'PUBKEY') {
        authOptions = "PUBLIC_KEY_REGISTRATION_DIALOG_URL=" + $('#fileSystemPubKeyRegistrationUrl').val();
    }

    var clientOptions = "";

    if (clientType === 'SAMBA') {
        clientOptions = "SAMBA_DOMAIN=" + $('#fileSystemSambaDomain').val();
    } else if (clientType === 'SMBJ') {
        clientOptions = "SAMBA_DOMAIN=" + $('#fileSystemSambaDomain').val()
                     + "\nSAMBA_SHARE_NAME=" + $('#fileSystemSambaShare').val();
    } else if (clientType === 'SFTP') {
        clientOptions = "SFTP_SERVER_PUBLIC_KEY=" + $('#fileSystemSftpServerPublicKey').val();
        if ( $( "#fileSystemDetailsSftpDirChoiceYes" ).length ) {
            var dirsRequired = $('input[name=fileSystemDirChoice]:checked').val();
            clientOptions +="\nUSER_DIRS_REQUIRED=" + dirsRequired;
        }
    } else if (clientType === 'IRODS' && $('#fileSystemIrodsConnectorHttp').prop('checked')) {
        clientOptions = "IRODS_HOME_DIR=" + $('#fileSystemIrodsHomeDir').val() + "\nIRODS_CONNECTOR=HTTP\n";
    } else if (clientType === 'IRODS') {
        clientOptions = "IRODS_ZONE=" + $('#fileSystemIrodsZone').val()
                    + "\nIRODS_HOME_DIR=" + $('#fileSystemIrodsHomeDir').val()
                    + "\nIRODS_PORT=" + $('#fileSystemIrodsPort').val()
                    + "\nIRODS_CSNEG=" + $('#fileSystemIrodsCsneg').val()
                    + "\nIRODS_AUTH=" + $('input[name="iRODSfileSystemAuthType"]:checked').val()+"\n";
    } else if (clientType === 'S3') {
        var s3Region = $('#fileSystemS3Region').val();
        var s3BucketName = $('#fileSystemS3BucketName').val();
        var s3PathStyleEnabled = $('#fileSystemS3PathStyleEnabled').prop('checked');
        if ($('#fileSystemClientTypeS3AWS').prop('checked')) {
            $('#fileSystemUrl').val("aws::" + s3Region);
        }
        clientOptions = "S3_REGION=" + s3Region
            + "\nS3_BUCKET_NAME=" + s3BucketName
            + "\nS3_PATH_STYLE_ACCESS_ENABLED=" + s3PathStyleEnabled;
    }

    var readAllowlist = collectAllowlistValue('Read');
    var writeAllowlist = collectAllowlistValue('Write');
    var fileSystem = {
            id: $('#fileSystemId').html(),
            name: $('#fileSystemName').val(),
            url: $('#fileSystemUrl').val(),
            disabled: $('input[name=fileSystemStatus]:checked').val() === "false",
            clientType: clientType,
            authType: authType,
            clientOptions: clientOptions,
            authOptions: authOptions,
            readAllowlist: authType === 'NONE' ? readAllowlist : null,
            writeAllowlist: authType === 'NONE' ? writeAllowlist : null
        };
    RS.blockPage(RS.msg("legacyjs.system.common.saving"));
    var jqxhr = RS.sendJsonPostRequestToUrl('/system/netfilesystem/save', fileSystem);
    jqxhr.done(function(result) {
        $().toastmessage('showSuccessToast', RS.msg("legacyjs.system.netFileSystem.fileSystemSaved"));
        showAllowlistWarnings(result);
        loadNetFileSystemsList();
    });
    jqxhr.fail(function () {
        // Show the server's error message rather than letting RS.ajaxFailed dump the
        // raw JSON body (toastmessage renders HTML, so escape it).
        var errorMsg = RS.extractAjaxErrorMessage(jqxhr);
        if (errorMsg) {
            showStickyError(RS.escapeHtml(errorMsg.trim()).replace(/\n/g, '<br/>'));
        } else {
            RS.ajaxFailed(RS.msg("legacyjs.system.netFileSystem.savingFileSystemAction"), false, jqxhr);
        }
    });
    jqxhr.always(function () {
         RS.unblockPage();
    });
    
    /* so html form submit is not called */
    return false;
}
//we currently only save the userDirsChoice for SFTP clients
//therefore we hide the choice from non SFTP clients but we also
//have to give it a value in the UI else the UI framework throws an error on save
function refreshClientTypeRows() {

    // retrieve default label values from system.properties 
    if (sysNetFileSysDetUrl === undefined) {
        sysNetFileSysDetUrl = $("label[for='fileSystemUrl']").text();
    }
    if (sysNetfileSysDetAuthPasswd === undefined) {
        sysNetfileSysDetAuthPasswd = $(
            '#fileSystemAuthTypePasswordSpan').text();
    }

    const isSambaClient = $('#fileSystemClientTypeSamba').prop('checked');
    const isSambaSmbjClient = isSambaClient && $(
        '#fileSystemClientTypeSambaSmbj').prop('checked');
    const isSftpClient = $('#fileSystemClientTypeSftp').prop('checked');
    const isIrodsClient = $('#fileSystemClientTypeIrods').prop('checked');
    const isIrodsHttp = isIrodsClient && $('#fileSystemIrodsConnectorHttp').prop('checked');
    const isIrodsJargon = isIrodsClient && !isIrodsHttp;
    const isS3Client = $('#fileSystemClientTypeS3').prop('checked');
    const isS3AWSClient = isS3Client && $('#fileSystemClientTypeS3AWS').prop('checked');
    const existingFileSystem = $('#fileSystemId').html().length;

    $('.fileSystemDetailsUrlRow').toggle(!isS3AWSClient);

    $('#fileSystemDetailsSftpDirChoiceRow').toggle(isSftpClient);
    if ($("#fileSystemDetailsSftpDirChoiceYes").length) {
        if ((existingFileSystem && !isSftpClient) || !existingFileSystem) {
            $('#fileSystemDetailsSftpDirChoiceYes').prop('checked', true);
        }
    }
    $('.fileSystemDetailsSambaRow').toggle(isSambaClient);
    $('.fileSystemDetailsSambaShareRow').toggle(
        isSambaClient && isSambaSmbjClient);
    $('#fileSystemSambaDomain').prop('required', isSambaClient);
    $('.fileSystemDetailsSftpRow').toggle(isSftpClient);
    $('#fileSystemSftpServerPublicKey').prop('required', isSftpClient);
    // HTTP is offered for a new file system only while irods.http.available is ALLOWED
    const isIrodsHttpAvailable = $('#fileSystemDetails').attr('data-irods-http-available') === 'true';
    $('.fileSystemDetailsIrodsConnectorRow').toggle(isIrodsClient && (isIrodsHttpAvailable || isIrodsHttp));
    $('.fileSystemDetailsIrodsZoneRow').toggle(isIrodsJargon);
    $('.fileSystemDetailsIrodsHomeDirRow').toggle(isIrodsClient);
    $('.fileSystemDetailsIrodsPortRow').toggle(isIrodsJargon);
    $('.fileSystemDetailsIrodsCsnegRow').toggle(isIrodsJargon);
    $('.fileSystemDetailsIrodsAuthRow').toggle(isIrodsJargon);

    // a hidden required field blocks the browser's submit
    $('#fileSystemIrodsZone').prop('required', isIrodsJargon);
    $('#fileSystemIrodsHomeDir').prop('required', isIrodsClient);
    $('#iRODSfileSystemAuthTypeNative').prop('required', isIrodsJargon);
    $('#iRODSfileSystemAuthTypePAM').prop('required', isIrodsJargon);

    $("label[for='fileSystemAuthTypePassword']").toggle(!isS3Client);
    $("label[for='fileSystemAuthTypePubKey']").toggle(isSftpClient);
    $("label[for='fileSystemAuthTypeNone']").toggle(isS3Client);

    $('.fileSystemDetailsS3Row').toggle(isS3Client);
    $('#fileSystemS3BucketName').prop('required', isS3Client);
    $('#fileSystemS3Region').prop('required', isS3Client);
    $('.fileSystemDetailsS3PathStyleRow').toggle(isS3Client && !isS3AWSClient);

    if (isS3Client) {
        $('#fileSystemAuthTypeNone').click();
    } else if (isSambaClient || isIrodsClient
            || (isSftpClient && $('#fileSystemAuthTypeNone').prop('checked'))) {
        $('#fileSystemAuthTypePassword').click();
    }
    $('#fileSystemAuthTypePasswordSpan').text(sysNetfileSysDetAuthPasswd);
    $("label[for='fileSystemUrl']").text(sysNetFileSysDetUrl);
    if (isIrodsHttp) {
        $("label[for='fileSystemUrl']").text(RS.msg("legacyjs.system.netFileSystem.irodsHttpApiUrlLabel"));
    } else if (isIrodsClient) {
        $("label[for='fileSystemUrl']").text(RS.msg("legacyjs.system.netFileSystem.irodsHostLabel"));
    }

    if (isSambaClient || isSambaSmbjClient) {
        $('#fileSystemUrl')
        .attr('title', RS.msg("legacyjs.system.netFileSystem.sambaUrlTitle"))
        .attr('pattern', '^smb://.*');
    } else if (isIrodsHttp) {
        // the server decides whether http is allowed
        $('#fileSystemUrl')
        .attr('title', RS.msg("legacyjs.system.netFileSystem.irodsHttpApiUrlTitle"))
        .attr('pattern', '^https?://.+');
    } else if (isIrodsClient) {
        $('#fileSystemUrl')
        .removeAttr('pattern')
        .attr('title', RS.msg("legacyjs.system.netFileSystem.irodsUrlTitle"));
    } else {
        $('#fileSystemUrl').removeAttr('title').removeAttr('pattern');
    }
    $('#fileSystemUrl').prop('required', !isS3AWSClient);

    refreshAllowlistRows();
}

function refreshAuthTypeRows() {
    var isPubKeyAuth = $('#fileSystemAuthTypePubKey').prop('checked');

    $('.fileSystemDetailsPubKeyRow').toggle(isPubKeyAuth);
    $('#fileSystemPubKeyRegistrationUrl').prop('required', isPubKeyAuth);
    refreshAllowlistRows();
}

function refreshAllowlistRows() {
    // Both isS3Client and isNoneAuth must be checked: the NONE radio's state can
    // linger from a prior S3 selection after switching client type.
    var isS3Client = $('#fileSystemClientTypeS3').prop('checked');
    var isNoneAuth = $('#fileSystemAuthTypeNone').prop('checked');
    var showAllowlists = isS3Client && isNoneAuth;
    var writeOnly = showAllowlists && $('#fileSystemLimitWriteYes').prop('checked');
    var writeNobody = showAllowlists && $('#fileSystemLimitWriteNobody').prop('checked');
    var showReadQuestion = writeOnly || writeNobody;

    $('.fileSystemDetailsAllowlistsRow').toggle(showAllowlists);
    $('#fileSystemWriteAllowlist').toggle(writeOnly);
    $('.fileSystemDetailsReadAllowlistRow').toggle(showReadQuestion);
    $('#fileSystemReadAllowlist').toggle(
        showReadQuestion && $('#fileSystemLimitReadYes').prop('checked'));

    $('#fileSystemLimitWriteNo').prop('required', showAllowlists);
    $('#fileSystemLimitReadNo').prop('required', showReadQuestion);
}

function setAllowlistFields(suffix, value) {
    var isEveryone = value === '*';
    var hasNames = typeof value === 'string' && value !== '' && !isEveryone;
    var isNobody = value === '' || value === null;
    $('#fileSystemLimit' + suffix + 'No').prop('checked', isEveryone);
    $('#fileSystemLimit' + suffix + 'Yes').prop('checked', hasNames);
    $('#fileSystemLimit' + suffix + 'Nobody').prop('checked', isNobody);
    $('#fileSystem' + suffix + 'Allowlist').val(hasNames ? value : '');
}

// If write is unrestricted, everyone writes (and therefore reads); force read='*'
// regardless of any orphan state in the hidden read radio/input.
function collectAllowlistValue(suffix) {
    if (suffix === 'Read' && $('#fileSystemLimitWriteNo').prop('checked')) {
        return '*';
    }
    var limit = $('input[name=fileSystemLimit' + suffix + ']:checked').val();
    if (limit === 'no') {
        return '*';
    }
    if (limit === 'nobody') {
        return '';
    }
    return $('#fileSystem' + suffix + 'Allowlist').val();
}

function showAllowlistWarnings(result) {
    if (!result) {
        return;
    }
    // toastmessage renders text as HTML, so escape the sysadmin-typed usernames.
    if (result.unknownReadAllowlistUsernames && result.unknownReadAllowlistUsernames.length) {
        showStickyWarning(
            RS.msg("legacyjs.system.netFileSystem.unknownReadAllowlistUsernames",
            RS.formatList(result.unknownReadAllowlistUsernames.map(RS.escapeHtml))));
    }
    if (result.unknownWriteAllowlistUsernames && result.unknownWriteAllowlistUsernames.length) {
        showStickyWarning(
            RS.msg("legacyjs.system.netFileSystem.unknownWriteAllowlistUsernames",
            RS.formatList(result.unknownWriteAllowlistUsernames.map(RS.escapeHtml))));
    }
}

function showStickyWarning(text) {
    $().toastmessage('showToast', { text: text, type: 'warning', sticky: true });
}

function showStickyError(text) {
    $().toastmessage('showToast', { text: text, type: 'error', sticky: true });
}

$(document).ready(function() {	
    
    $(document).on('click', '#netFileSystemLink', loadNetFileSystemsList);
    $(document).on('click', '.fileSystemDetailsButton', showFileSystemDetails);
    $(document).on('click', '.fileSystemDeleteButton', deleteFileSystem);
    $(document).on('change', 'input[name="fileSystemClientType"]', refreshClientTypeRows);
    $(document).on('change', 'input[name="fileSystemClientTypeSamba"]', refreshClientTypeRows);
    $(document).on('change', 'input[name="fileSystemClientTypeS3"]', refreshClientTypeRows);
    $(document).on('change', 'input[name="fileSystemIrodsConnector"]', refreshClientTypeRows);
    $(document).on('change', 'input[name="fileSystemAuthType"]', refreshAuthTypeRows);
    $(document).on('change', 'input[name="fileSystemLimitRead"]', refreshAllowlistRows);
    $(document).on('change', 'input[name="fileSystemLimitWrite"]', refreshAllowlistRows);
    $(document).on('click','#addNewFileSystem', addNewFileSystem);
    $(document).on('submit', '#fileSystemDetailsForm', saveFileSystem);
});
