import React, { useEffect, useState } from 'react';
import JSZip from 'jszip';
import {
  LineChart,ReferenceLine,
  Line,
  XAxis,
  YAxis,
  CartesianGrid,
  Tooltip,
  ResponsiveContainer,
  ScatterChart,
  Scatter,
} from 'recharts';

const timeFormatter = (ts) =>
  new Intl.DateTimeFormat('it-IT', {
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
    timeZone: 'Europe/Rome',
  }).format(new Date(ts));

const getTimestampFromRange = (range) => {
  const now = new Date();
  let past = new Date();

  switch (range) {
    case '1d':
      past.setDate(now.getDate() - 1);
      break;
    case '7d':
      past.setDate(now.getDate() - 7);
      break;
    case '1m':
      past.setMonth(now.getMonth() - 1);
      break;
    case '6m':
      past.setMonth(now.getMonth() - 6);
      break;
    case '1y':
      past.setFullYear(now.getFullYear() - 1);
      break;
    default:
      return null;
  }

  return past.toISOString().replace(/:/g, '-').split('.')[0]; // formato compatibile con il tuo API
};

function App() {
  const [data, setData] = useState([]);
  const [error, setError] = useState(null);
  const [loading, setLoading] = useState(false);
  const [timestamp, setTimestamp] = useState(null);
  const [threshold, setThreshold] = useState('');

  useEffect(() => {
    if (!timestamp) return;

    async function load() {
      setLoading(true);
      setError(null);
      setData([]);

      try {
        const presignUrl = `/api/inference/getPredictionZip?timestamp=${timestamp}`;
        console.log('1) Chiamata per ottenere presigned URL:', presignUrl);

        const res1 = await fetch(presignUrl);
        if (!res1.ok) {
          const errText = await res1.text();
          throw new Error(`Errore presign (${res1.status}): ${errText}`);
        }

        const json = await res1.json();
        const zipUrl = json.url;
        if (!zipUrl) {
          throw new Error('Risposta invalida: manca il campo "url"');
        }

        console.log('2) Scarico prediction_all.zip da:', zipUrl);

        const res2 = await fetch(zipUrl);
        if (!res2.ok) {
          const errText = await res2.text();
          throw new Error(`Errore download zip (${res2.status}): ${errText}`);
        }

        const zipArrayBuffer = await res2.arrayBuffer();
        console.log('→ Byte ZIP ricevuti:', zipArrayBuffer.byteLength);

        const mainZip = await JSZip.loadAsync(zipArrayBuffer);
        const allFileNames = Object.keys(mainZip.files);
        console.log('📦 Contenuto zip principale:', allFileNames);

        const innerZipNames = allFileNames.filter((f) => f.endsWith('.zip'));
        console.log(`→ Trovati ${innerZipNames.length} file .zip interni:`, innerZipNames);

        const allPoints = [];

        for (const zipName of innerZipNames) {
          const nestedZipBuffer = await mainZip.file(zipName).async('arraybuffer');
          let nestedZip;
          try {
            nestedZip = await JSZip.loadAsync(nestedZipBuffer);
          } catch (e) {
            console.warn(`⚠️ Errore nel parsing di ${zipName}:`, e);
            continue;
          }

          const metaText = await nestedZip.file('IMU_pred_meta.json').async('string');
          const meta = JSON.parse(metaText);
          const start = new Date(meta.start_iso8601);

          const timeSensor = meta.sensors.find((s) => s.channels.includes('time'));
          const valSensor = meta.sensors.find((s) => s.channels.length > 1);

          const timeBuf = await nestedZip.file(timeSensor.file_name).async('arraybuffer');
          const valsBuf = await nestedZip.file(valSensor.file_name).async('arraybuffer');

          const tv = new DataView(timeBuf);
          const vv = new DataView(valsBuf);
          const n = meta.rows, m = valSensor.channels.length;

          for (let i = 0; i < n; i++) {
            const relSec = tv.getFloat64(i * 8, true);
            const t = new Date(start.getTime() + relSec * 1000);
            const point = { time: t.getTime() };
            for (let j = 0; j < m; j++) {
              const raw = vv.getFloat64((i * m + j) * 8, true);
              point[valSensor.channels[j]] = raw * (valSensor.scale_factors[j] ?? 1);
            }
            allPoints.push(point);
          }
        }

        allPoints.sort((a, b) => a.time - b.time);
        console.log('Totale punti raccolti:', allPoints.length);
        setData(allPoints);
      } catch (e) {
        console.error('Errore load():', e);
        setError(e.message);
      } finally {
        setLoading(false);
      }
    }

    load();
  }, [timestamp]);

  const handleRangeClick = (rangeKey) => {
    const ts = getTimestampFromRange(rangeKey);
    setTimestamp(ts);
  };

  if (!timestamp) {
  return (
    <div style={{ padding: '1rem' }}>
      <h2>Seleziona un intervallo di tempo</h2>

      <div style={{ marginBottom: '1rem' }}>
        <label>
          Soglia tremor_power per la media:{' '}
          <input
            type="number"
            step="any"
            value={threshold}
            onChange={(e) => setThreshold(e.target.value)}
            placeholder="Es: 0.0001"
            style={{ padding: '0.4rem', width: '150px', fontSize: '1rem' }}
          />
        </label>
      </div>

      <div style={{ display: 'flex', gap: '1rem', flexWrap: 'wrap' }}>
        {['1d', '7d', '1m', '6m', '1y'].map((rangeKey) => (
          <button
            key={rangeKey}
            onClick={() => {
              if (!threshold || isNaN(Number(threshold))) {
                alert('Inserisci una soglia numerica valida prima di continuare.');
                return;
              }
              setTimestamp(getTimestampFromRange(rangeKey));
            }}
          >
            {rangeKey === '1d' && 'Ultimo giorno'}
            {rangeKey === '7d' && 'Ultima settimana'}
            {rangeKey === '1m' && 'Ultimo mese'}
            {rangeKey === '6m' && 'Ultimi 6 mesi'}
            {rangeKey === '1y' && 'Ultimo anno'}
          </button>
        ))}
      </div>
    </div>
  );
}

  if (error) return <p style={{ color: 'red' }}>Errore: {error}</p>;
  if (loading || !data.length) return <p>Caricamento dati…</p>;

    if (!threshold || isNaN(Number(threshold))) {
      return (
        <div style={{ padding: '1rem' }}>
          <h3>Inserisci una soglia per il calcolo della media (es: 0.0001):</h3>
          <input
            type="number"
            step="any"
            value={threshold}
            onChange={(e) => setThreshold(e.target.value)}
            style={{ padding: '0.5rem', fontSize: '1rem', width: '200px' }}
            placeholder="Es: 0.0001"
          />
        </div>
      );
    }

 const filteredValues = data
  .map(d => d.tremor_power)
  .filter(val => val > parseFloat(threshold));
const meanTremorPower = filteredValues.reduce((acc, val) => acc + val, 0) / filteredValues.length;
  return (
    <div style={{ padding: '1rem' }}>
      <h2>Dati caricati da: {timestamp.replace(/T/, ' ').replace(/-/g, ':')}</h2>

      {/* Tremor Power */}
      <div style={{ height: 300, marginBottom: '2rem' }}>
        <h3>Tremor Power over Time</h3>
        <ResponsiveContainer>
          <LineChart data={data}>
            <CartesianGrid strokeDasharray="3 3" />
            <XAxis dataKey="time" type="number" domain={['dataMin', 'dataMax']} tickFormatter={timeFormatter} />
            <YAxis />
            <Tooltip labelFormatter={timeFormatter} />
            <Line type="monotone" dataKey="tremor_power" dot={false} strokeWidth={2} />
            <ReferenceLine
              y={meanTremorPower}
              stroke="red"
              strokeDasharray="6 6"
              label={{ value: 'Media > 0.0001', position: 'right', fill: 'red' }}
            />
          </LineChart>
        </ResponsiveContainer>
      </div>

      {/* Tremor Probability */}
      <div style={{ height: 300, marginBottom: '2rem' }}>
        <h3>Tremor Probability over Time</h3>
        <ResponsiveContainer>
          <LineChart data={data}>
            <CartesianGrid strokeDasharray="3 3" />
            <XAxis dataKey="time" type="number" domain={['dataMin', 'dataMax']} tickFormatter={timeFormatter} />
            <YAxis domain={[0, Math.max(...data.map((d) => d.pred_tremor_proba)) * 1.2]} />
            <Tooltip labelFormatter={timeFormatter} formatter={(v) => v.toFixed(3)} />
            <Line type="monotone" dataKey="pred_tremor_proba" dot={false} strokeWidth={2} />
          </LineChart>
        </ResponsiveContainer>
      </div>

      {/* Arm at Rest */}
      <div style={{ height: 200, marginBottom: '2rem' }}>
        <h3>Arm at Rest Over Time</h3>
        <ResponsiveContainer>
          <ScatterChart>
            <CartesianGrid strokeDasharray="3 3" />
            <XAxis dataKey="time" type="number" domain={['dataMin', 'dataMax']} tickFormatter={timeFormatter} />
            <YAxis dataKey="pred_arm_at_rest" type="number" domain={[0, 2]} ticks={[0, 1, 2]} />
            <Tooltip labelFormatter={timeFormatter} formatter={(v) => v} />
            <Scatter
              name="Arm at Rest"
              data={data}
              shape={({ cx, cy, payload }) =>
                payload.pred_arm_at_rest === 1 ? <circle cx={cx} cy={cy} r={4} fill="#8884d8" /> : null
              }
            />
          </ScatterChart>
        </ResponsiveContainer>
      </div>
    </div>
  );
}

export default App;