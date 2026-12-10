'use strict';

const { app, Menu } = require('electron');

/** Menu in italiano. Sul Mac serve anche perché funzionino Copia e Incolla da tastiera. */
function creaMenu(azioni) {
    const mac = process.platform === 'darwin';
    const sviluppo = app.isPackaged ? [] : [{ type: 'separator' }, { role: 'toggleDevTools', label: 'Strumenti per sviluppatori' }];
    const modello = [
        ...(mac ? [{
            label: app.name,
            submenu: [
                { role: 'about', label: 'Informazioni su PICUS' },
                { type: 'separator' },
                { role: 'hide', label: 'Nascondi PICUS' },
                { role: 'hideOthers', label: 'Nascondi altre' },
                { role: 'unhide', label: 'Mostra tutte' },
                { type: 'separator' },
                { role: 'quit', label: 'Esci da PICUS' },
            ],
        }] : [{
            label: 'File',
            submenu: [{ role: 'quit', label: 'Esci' }],
        }]),
        {
            label: 'Modifica',
            submenu: [
                { role: 'undo', label: 'Annulla' },
                { role: 'redo', label: 'Ripeti' },
                { type: 'separator' },
                { role: 'cut', label: 'Taglia' },
                { role: 'copy', label: 'Copia' },
                { role: 'paste', label: 'Incolla' },
                { role: 'selectAll', label: 'Seleziona tutto' },
            ],
        },
        {
            label: 'Vista',
            submenu: [
                { label: 'Pagina iniziale', accelerator: 'CmdOrCtrl+Shift+H', click: azioni.paginaIniziale },
                { label: 'Indietro', accelerator: mac ? 'Cmd+[' : 'Alt+Left', click: azioni.indietro },
                { label: 'Avanti', accelerator: mac ? 'Cmd+]' : 'Alt+Right', click: azioni.avanti },
                { role: 'reload', label: 'Ricarica' },
                { type: 'separator' },
                { role: 'resetZoom', label: 'Dimensione reale' },
                { role: 'zoomIn', label: 'Ingrandisci' },
                { role: 'zoomOut', label: 'Riduci' },
                { type: 'separator' },
                { role: 'togglefullscreen', label: 'Schermo intero' },
                ...sviluppo,
            ],
        },
        {
            label: 'Finestra',
            submenu: mac
                ? [{ role: 'minimize', label: 'Riduci a icona' }, { role: 'zoom', label: 'Ridimensiona' },
                    { type: 'separator' }, { role: 'front', label: 'Porta tutto in primo piano' }]
                : [{ role: 'minimize', label: 'Riduci a icona' }, { role: 'close', label: 'Chiudi' }],
        },
        ...(mac ? [] : [{
            label: 'Aiuto',
            submenu: [{ label: 'Informazioni su PICUS', click: azioni.informazioni }],
        }]),
    ];
    return Menu.buildFromTemplate(modello);
}

module.exports = { creaMenu };
