import { avviaDashboard } from './avvio-dashboard.js';

// Punto d'ingresso delle tre dashboard: tutta la logica vive nei moduli importati da avvio-dashboard.js.
if (typeof document !== 'undefined' && document.getElementById('logout')) avviaDashboard();
