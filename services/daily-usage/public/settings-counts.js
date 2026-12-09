const themeLabels = {
  'material-you': 'Material You', 'tokyo-night': 'Tokyo Night', 'tokyo-day': 'Tokyo Day',
  'catppuccin-latte': 'Catppuccin Latte', 'catppuccin-frappe': 'Catppuccin Frappé',
  'rose-pine-dawn': 'Rosé Pine Dawn', 'rose-pine': 'Rosé Pine',
  'solarized-light': 'Solarized Light', 'solarized-dark': 'Solarized Dark',
  'atom-one-light': 'Atom One Light', 'atom-one-dark': 'Atom One Dark',
  alucard: 'Alucard', dracula: 'Dracula', 'amoled-black': 'AMOLED Black', custom: 'Custom theme',
};
const fontLabels = {
  Geist: 'Geist', Alata: 'Alata', AtkinsonHyperlegible: 'Atkinson Hyperlegible',
  IbmPlexSans: 'IBM Plex Sans', System: 'System sans serif', Custom: 'Custom font',
};
const choices = { theme: themeLabels, font: fontLabels };
export const settingsSections = [
  { title: 'Theme', choice: 'theme' },
  { title: 'Font', choice: 'font' },
  { title: 'Features', flags: { compactFeed: 'Compact feed', customCategories: 'Custom categories' } },
  { title: 'Accessibility & Developer Options', flags: { reduceMotion: 'Reduce motion', developerOptions: 'Developer options' } },
];
const flags = new Set(settingsSections.flatMap(section => Object.keys(section.flags ?? {})));

export function validSettings(settings) {
  if (settings === undefined) return true;
  if (!settings || typeof settings !== 'object' || Array.isArray(settings)) return false;
  const entries = Object.entries(settings);
  return entries.length > 0 && entries.every(([key, value]) => flags.has(key)
    ? typeof value === 'boolean'
    : Object.hasOwn(choices, key) && typeof value === 'string' && Object.hasOwn(choices[key], value));
}

export function dailySettingsRows(counts, section) {
  if (section.choice) {
    const labels = choices[section.choice];
    return counts.filter(row => row.setting === section.choice && Object.hasOwn(labels, row.choice))
      .map(row => ({ label: labels[row.choice], devices: row.devices }));
  }
  const rows = [];
  for (const [setting, label] of Object.entries(section.flags)) {
    const reported = counts.filter(row => row.setting === setting);
    if (reported.length) rows.push({ label,
      devices: reported.find(row => row.choice === 'true')?.devices ?? '0' });
  }
  return rows;
}
