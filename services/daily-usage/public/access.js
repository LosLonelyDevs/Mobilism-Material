export const PAGES = [
  { id: 'overview', href: '/', label: 'Overview', icon: 'home' },
  { id: 'app-usage', href: '/app-usage', label: 'Usage', icon: 'chart' },
  { id: 'following-cache', href: '/following-cache', label: 'Cache', title: 'Followed App Cache', icon: 'cache' },
  { id: 'app-controls', href: '/app-controls', label: 'Controls', icon: 'controls' },
  { id: 'gates', href: '/gates', label: 'Gates', icon: 'gates' },
];

export function canAccess(user, page) {
  if (!user) return false;
  if (page === 'account') return true;
  if (page === 'users') return user.isAdmin === true;
  if (page === 'following-cache' && user.isAdmin) return true;
  return PAGES.some(item => item.id === page) && (user.isOwner === true || user.pages?.includes(page));
}

export function navigation(user) {
  return [...PAGES, { id: 'users', href: '/users', label: 'Users', icon: 'users' },
    { id: 'account', href: '/account', label: 'My account', icon: 'account' }].filter(page => canAccess(user, page.id));
}
