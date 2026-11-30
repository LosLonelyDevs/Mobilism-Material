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
const features = {
  developerOptions: 'Developer options', compactFeed: 'Compact feed',
  reduceMotion: 'Reduce motion', customCategories: 'Custom categories',
};

export function validSettings(settings) {
  if (settings === undefined) return true;
  if (!settings || typeof settings !== 'object' || Array.isArray(settings)) return false;
  const entries = Object.entries(settings);
  return entries.length > 0 && entries.every(([key, value]) => Object.hasOwn(features, key)
    ? typeof value === 'boolean'
    : Object.hasOwn(choices, key) && typeof value === 'string' && Object.hasOwn(choices[key], value));
}

export function dailySettingsRows(counts) {
  const rows = [];
  for (const [setting, label] of Object.entries(features)) {
    const reported = counts.filter(row => row.setting === setting);
    if (reported.length) rows.push({ label, selection: 'Enabled',
      devices: reported.find(row => row.choice === 'true')?.devices ?? '0' });
  }
  for (const [setting, labels] of Object.entries(choices)) {
    const reported = counts.filter(row => row.setting === setting && Object.hasOwn(labels, row.choice));
    for (const row of reported) rows.push({ label: setting === 'theme' ? 'Theme' : 'Font',
      selection: labels[row.choice], devices: row.devices });
  }
  return rows;
}
