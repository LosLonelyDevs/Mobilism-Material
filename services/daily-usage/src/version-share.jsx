import React from 'react';
import { percentage, versionColor } from '../public/metrics';

const number = new Intl.NumberFormat();

export default function VersionShare({ versions, total }) {
  if (total === 0n) return <p className="version-share-empty">No version reports today.</p>;
  const ranked = versions.filter(version => version.devices > 0n);
  let clients = 0n;
  const slices = ranked.slice(0, 5).map(version => {
    const start = Number(clients) / Number(total) * 100;
    clients += version.devices;
    const end = Number(clients) / Number(total) * 100;
    const color = versionColor(version.key);
    return { ...version, color, stop: `${color} ${start}% ${end}%` };
  });
  const stops = slices.map(slice => slice.stop);
  const other = total - clients;
  if (other > 0n) stops.push(`var(--text-muted) ${Number(clients) / Number(total) * 100}% 100%`);
  return <figure className="version-share">
    <figcaption>{other > 0n ? 'Top 5 versions by clients' : 'Clients by app version'}</figcaption>
    <div className="version-share-body">
      <div className="version-share-pie" aria-hidden="true" style={{ background: stops.length === 1
        ? slices[0].color : `conic-gradient(${stops.join(', ')})` }} />
      <ul className="version-share-legend">{slices.map(slice => <li key={slice.key}>
        <span className="version-share-dot" aria-hidden="true" style={{ background: slice.color }} />
        <span>{slice.label}</span><span className="version-share-count">{number.format(slice.devices)} {slice.devices === 1n ? 'client' : 'clients'}</span>
        <strong>{slice.share === 0 ? '<0.1' : number.format(slice.share)}%</strong>
      </li>)}</ul>
    </div>
    {other > 0n && <small className="version-share-remainder">{ranked.length - slices.length} other {ranked.length - slices.length === 1 ? 'version' : 'versions'} · {number.format(other)} {other === 1n ? 'client' : 'clients'} · {percentage(other, total) || '<0.1'}%</small>}
  </figure>;
}
