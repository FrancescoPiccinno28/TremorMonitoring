// local_server.js
const express   = require("express");
const multer    = require("multer");
const fs        = require("fs");
const path      = require("path");

const app       = express();
const PORT      = 4000;
const UPLOAD_DIR= path.join(__dirname, "uploads");

// Assicuriamoci che la cartella base esista
if (!fs.existsSync(UPLOAD_DIR)) fs.mkdirSync(UPLOAD_DIR);

// Middleware per generare un batchId unico per ogni richiesta
app.use((req, res, next) => {
    // usa il timestamp come ID; potresti usare anche uuid.v4()
    req.batchId = Date.now().toString();
    next();
});

// Configuriamo Multer per salvare in uploads/<batchId>/
const storage = multer.diskStorage({
    destination: (req, file, cb) => {
        const batchDir = path.join(UPLOAD_DIR, req.batchId);
        fs.mkdirSync(batchDir, { recursive: true });
        cb(null, batchDir);
    },
    filename: (req, file, cb) => {
        cb(null, file.originalname);
    }
});
const upload = multer({ storage });

// Endpoint TSDF
app.post(
    "/api/tsdf",
    upload.fields([
        { name: "metadata", maxCount: 1 },
        { name: "time",     maxCount: 1 },
        { name: "values",   maxCount: 1 }
    ]),
    (req, res) => {
        console.log(` Ricevuto batch ${req.batchId}:`);
        for (const [field, files] of Object.entries(req.files)) {
            files.forEach(f => {
                console.log(` • ${field}: ${f.filename}`);
            });
        }
        res.status(200).send(`Batch ${req.batchId} salvato`);
    }
);

app.listen(PORT, "0.0.0.0", () => {
    console.log(`TSDF ingest server in ascolto su http://0.0.0.0:${PORT}/api/tsdf`);
});