export interface AvatarShapeItem {
  id: 'circle' | 'squircle' | 'hexagon' | 'diamond';
  title: string;
}

export interface AvatarFrameItem {
  id: string;
  title: string;
  colors: string[];
  animated?: boolean;
  orbital?: boolean;
  seasonalNewYear?: boolean;
  category: 'classic' | 'orbital' | 'seasonal';
}

export interface AboutGlowItem {
  id: string;
  title: string;
  colors: string[];
  seasonalNewYear?: boolean;
}

export interface PassCardDesignItem {
  id: string;
  title: string;
  gradient: [string, string, string];
  accent: string;
  seasonalNewYear?: boolean;
}

export interface BannerPresetItem {
  id: string;
  title: string;
  gradient: string;
  accent: string;
  seasonalNewYear?: boolean;
}

export interface ProfileEffectItem {
  id: string;
  title: string;
  description: string;
}

export const AVATAR_SHAPES: AvatarShapeItem[] = [
  { id: 'circle', title: 'Круг' },
  { id: 'squircle', title: 'Скруглённый квадрат' },
  { id: 'hexagon', title: 'Шестиугольник' },
  { id: 'diamond', title: 'Ромб' },
];

export const AVATAR_FRAMES: AvatarFrameItem[] = [
  { id: 'none', title: 'Без рамки', colors: ['transparent'], category: 'classic' },

  // 6 Orbital particle/ring frames
  {
    id: 'orbital_rings',
    title: 'Орбитальные кольца',
    colors: ['#38BDF8', '#818CF8', '#22D3EE'],
    animated: true,
    orbital: true,
    category: 'orbital',
  },
  {
    id: 'stardust_halo',
    title: 'Звёздный нимб',
    colors: ['#FDE047', '#F97316', '#EC4899'],
    animated: true,
    orbital: true,
    category: 'orbital',
  },
  {
    id: 'cyber_orbiter',
    title: 'Кибер-орбита',
    colors: ['#00FF7F', '#00D2FF', '#A855F7'],
    animated: true,
    orbital: true,
    category: 'orbital',
  },
  {
    id: 'aurora_crown',
    title: 'Сияющая корона',
    colors: ['#34D399', '#38BDF8', '#C084FC'],
    animated: true,
    orbital: true,
    category: 'orbital',
  },
  {
    id: 'ruby_reactor',
    title: 'Рубиновый реактор',
    colors: ['#FF1744', '#FB923C', '#FDE047'],
    animated: true,
    orbital: true,
    category: 'orbital',
  },
  {
    id: 'prism_shards',
    title: 'Призменные осколки',
    colors: ['#E2E8F0', '#38BDF8', '#F472B6'],
    animated: true,
    orbital: true,
    category: 'orbital',
  },

  // 3 Seasonal New Year frames
  {
    id: 'garland_neon',
    title: 'Новогодняя гирлянда',
    colors: ['#EF4444', '#22C55E', '#FACC15', '#38BDF8'],
    animated: true,
    orbital: true,
    seasonalNewYear: true,
    category: 'seasonal',
  },
  {
    id: 'frost_crystal',
    title: 'Ледяной кристалл',
    colors: ['#E0F2FE', '#38BDF8', '#7DD3FC'],
    animated: true,
    orbital: true,
    seasonalNewYear: true,
    category: 'seasonal',
  },
  {
    id: 'evergreen_gold',
    title: 'Еловое золото',
    colors: ['#15803D', '#FACC15', '#4ADE80'],
    animated: true,
    seasonalNewYear: true,
    category: 'seasonal',
  },

  // 17 Classic & Rotating Metallic/Neon frames (total = 27)
  { id: 'silver', title: 'Серебро', colors: ['#E2E8F0', '#94A3B8'], animated: false, category: 'classic' },
  { id: 'gold', title: 'Чистое золото', colors: ['#FDE047', '#D97706'], animated: true, category: 'classic' },
  { id: 'neon_cyber', title: 'Кибер-неон', colors: ['#00D2FF', '#BF00FF'], animated: true, category: 'classic' },
  { id: 'crimson_pulse', title: 'Алый пульс', colors: ['#FF1744', '#FB7185'], animated: true, category: 'classic' },
  { id: 'emerald_spark', title: 'Изумрудный импульс', colors: ['#00FF7F', '#059669'], animated: true, category: 'classic' },
  { id: 'obsidian_edge', title: 'Обсидиан', colors: ['#475569', '#0F172A', '#94A3B8'], animated: false, category: 'classic' },
  { id: 'sunset_blaze', title: 'Закат', colors: ['#F97316', '#EC4899', '#8B5CF6'], animated: true, category: 'classic' },
  { id: 'ice_prism', title: 'Арктика', colors: ['#BAE6FD', '#0284C7', '#E0F2FE'], animated: true, category: 'classic' },
  { id: 'violet_storm', title: 'Фиолетовый шторм', colors: ['#A855F7', '#6366F1', '#EC4899'], animated: true, category: 'classic' },
  { id: 'platinum_mirror', title: 'Платина', colors: ['#F8FAFC', '#CBD5E1', '#64748B'], animated: true, category: 'classic' },
  { id: 'toxic_lime', title: 'Токсичный лайм', colors: ['#A3E635', '#22C55E'], animated: true, category: 'classic' },
  { id: 'cobalt_steel', title: 'Кобальт', colors: ['#3B82F6', '#1D4ED8', '#60A5FA'], animated: true, category: 'classic' },
  { id: 'rose_quartz', title: 'Розовый кварц', colors: ['#FDA4AF', '#E11D48', '#FBCFE8'], animated: true, category: 'classic' },
  { id: 'amber_flare', title: 'Янтарь', colors: ['#FBBF24', '#B45309', '#FDE68A'], animated: true, category: 'classic' },
  { id: 'titanium_dark', title: 'Тёмный титан', colors: ['#64748B', '#1E293B', '#E2E8F0'], animated: false, category: 'classic' },
  { id: 'aurora_borealis', title: 'Аврора', colors: ['#2DD4BF', '#38BDF8', '#A855F7'], animated: true, category: 'classic' },
  { id: 'solar_eclipse', title: 'Затмение', colors: ['#F59E0B', '#111827', '#EF4444'], animated: true, category: 'classic' },
];

export const FRAME_LEGACY_ALIASES: Record<string, string> = {
  silver_ring: 'silver',
  gold_crown: 'gold',
  neon_glow: 'neon_cyber',
};

export function normalizeFrameId(raw?: string | null): string {
  const clean = String(raw || 'none').trim();
  const mapped = FRAME_LEGACY_ALIASES[clean] || clean;
  if (AVATAR_FRAMES.some((f) => f.id === mapped)) return mapped;
  return 'none';
}

export function getVisibleAvatarFrames(isNewYearActive: boolean): AvatarFrameItem[] {
  return AVATAR_FRAMES.filter((f) => !f.seasonalNewYear || isNewYearActive);
}

export const ABOUT_GLOW_EFFECTS: AboutGlowItem[] = [
  { id: 'none', title: 'Без свечения', colors: [] },
  { id: 'neon_orbit', title: 'Неоновая орбита', colors: ['#00D2FF', '#BF00FF'] },
  { id: 'corner_hud', title: 'HUD-углы', colors: ['#38BDF8', '#22D3EE'] },
  { id: 'prism_sweep', title: 'Призменный блик', colors: ['#F8FAFC', '#38BDF8', '#EC4899'] },
  { id: 'aurora_flow', title: 'Северное сияние', colors: ['#34D399', '#38BDF8', '#A855F7'] },
  {
    id: 'frost_sparkle',
    title: 'Морозное сияние',
    colors: ['#BAE6FD', '#38BDF8', '#FCD34D'],
    seasonalNewYear: true,
  },
  { id: 'double_chrome', title: 'Двойной хром', colors: ['#E2E8F0', '#94A3B8'] },
  { id: 'glass_shimmer', title: 'Стеклянный перелив', colors: ['#FFFFFF', '#94A3B8'] },
  { id: 'left_beacon', title: 'Левый маяк', colors: ['#38BDF8', '#0284C7'] },
  { id: 'top_aurora', title: 'Верхний рассвет', colors: ['#A855F7', '#EC4899'] },
  { id: 'lime_pulse', title: 'Лайм-пульс', colors: ['#84CC16', '#22C55E'] },
  { id: 'cyan_aura', title: 'Киан-аура', colors: ['#06B6D4', '#3B82F6'] },
  { id: 'violet_mist', title: 'Фиолетовый туман', colors: ['#8B5CF6', '#D946EF'] },
  { id: 'crimson_line', title: 'Алая линия', colors: ['#EF4444', '#F43F5E'] },
  { id: 'amber_warm', title: 'Тёплый янтарь', colors: ['#F59E0B', '#D97706'] },
  { id: 'emerald_soft', title: 'Мягкий изумруд', colors: ['#10B981', '#059669'] },
  { id: 'stealth_gold', title: 'Скрытое золото', colors: ['#FACC15', '#78350F'] },
  { id: 'silver_edge', title: 'Серебряная грань', colors: ['#CBD5E1', '#475569'] },
];

export function getVisibleAboutGlows(isNewYearActive: boolean): AboutGlowItem[] {
  return ABOUT_GLOW_EFFECTS.filter((g) => !g.seasonalNewYear || isNewYearActive);
}

export const BANNER_PRESETS: BannerPresetItem[] = [
  {
    id: 'obsidian_mesh',
    title: 'Тёмный графит',
    gradient: 'linear-gradient(135deg, #0B0D12 0%, #1F2430 55%, #0B0D12 100%)',
    accent: '#94A3B8',
  },
  {
    id: 'midnight_aurora',
    title: 'Ночная аврора',
    gradient: 'linear-gradient(135deg, #041024 0%, #0F2F5F 50%, #241046 100%)',
    accent: '#38BDF8',
  },
  {
    id: 'crimson_grid',
    title: 'Кармин',
    gradient: 'linear-gradient(135deg, #16040A 0%, #4A0D1C 50%, #120307 100%)',
    accent: '#FF1744',
  },
  {
    id: 'emerald_matrix',
    title: 'Изумруд',
    gradient: 'linear-gradient(135deg, #03150B 0%, #0B3D20 50%, #04140B 100%)',
    accent: '#00FF7F',
  },
  {
    id: 'gold_horizon',
    title: 'Золотой горизонт',
    gradient: 'linear-gradient(135deg, #120E04 0%, #3E2D07 50%, #141005 100%)',
    accent: '#FFD700',
  },
  {
    id: 'winter_frost',
    title: 'Зимний иней',
    gradient: 'linear-gradient(135deg, #061428 0%, #143A66 55%, #091B36 100%)',
    accent: '#7DD3FC',
    seasonalNewYear: true,
  },
];

export const PROFILE_EFFECTS: ProfileEffectItem[] = [
  { id: 'none', title: 'Без эффекта', description: 'Чистый профиль' },
  { id: 'particles', title: 'Частицы', description: 'Лёгкое сияние точек' },
  { id: 'aurora_waves', title: 'Волны авроры', description: 'Плавный перелив фона' },
  { id: 'cyber_grid', title: 'Кибер-сетка', description: 'Технологичный фон' },
  { id: 'snow_gentle', title: 'Снежинки', description: 'Зимний эффект профиля' },
];

export const PASS_CARD_DESIGNS: PassCardDesignItem[] = [
  {
    id: 'OBSIDIAN_TITANIUM',
    title: 'Чёрный титан',
    gradient: ['#0C0F16', '#182030', '#0A0D14'],
    accent: '#E2E8F0',
  },
  {
    id: 'MIDNIGHT_SAPPHIRE',
    title: 'Полуночный сапфир',
    gradient: ['#04132C', '#0B2B5C', '#071B3D'],
    accent: '#38BDF8',
  },
  {
    id: 'EMERALD_CIRCUIT',
    title: 'Изумрудный контур',
    gradient: ['#031D12', '#0B462B', '#052718'],
    accent: '#34D399',
  },
  {
    id: 'GOLD_PRESTIGE',
    title: 'Золотой престиж',
    gradient: ['#1D1504', '#4B360A', '#221805'],
    accent: '#FACC15',
  },
  {
    id: 'CRIMSON_PULSE',
    title: 'Алый импульс',
    gradient: ['#20050B', '#540F20', '#1D060C'],
    accent: '#FB7185',
  },
  {
    id: 'ARCTIC_SILVER',
    title: 'Арктическое серебро',
    gradient: ['#1E293B', '#475569', '#0F172A'],
    accent: '#F8FAFC',
  },
  {
    id: 'ROYAL_VIOLET',
    title: 'Королевский фиолет',
    gradient: ['#1A0B2E', '#421973', '#160926'],
    accent: '#C084FC',
  },
  {
    id: 'GRAPHITE_CARBON',
    title: 'Графит карбон',
    gradient: ['#141619', '#272B33', '#101215'],
    accent: '#CBD5E1',
  },
  {
    id: 'NEW_YEAR_FROST',
    title: 'Зимний иней',
    gradient: ['#071D38', '#15477A', '#0A2546'],
    accent: '#7DD3FC',
    seasonalNewYear: true,
  },
  {
    id: 'NEW_YEAR_GOLD',
    title: 'Новогоднее золото',
    gradient: ['#122618', '#1D4628', '#3E2E08'],
    accent: '#FDE047',
    seasonalNewYear: true,
  },
];

const PASS_DESIGN_LEGACY_ALIASES: Record<string, string> = {
  classic: 'OBSIDIAN_TITANIUM',
  obsidian: 'OBSIDIAN_TITANIUM',
  sapphire: 'MIDNIGHT_SAPPHIRE',
  emerald: 'EMERALD_CIRCUIT',
  gold: 'GOLD_PRESTIGE',
  crimson: 'CRIMSON_PULSE',
  silver: 'ARCTIC_SILVER',
  violet: 'ROYAL_VIOLET',
  carbon: 'GRAPHITE_CARBON',
  new_year_frost: 'NEW_YEAR_FROST',
  new_year_gold: 'NEW_YEAR_GOLD',
};

export function normalizePassDesignId(
  rawId?: string | null,
  isNewYearActive = false
): string {
  const raw = String(rawId || '').trim();
  const mapped = PASS_DESIGN_LEGACY_ALIASES[raw.toLowerCase()] || raw.toUpperCase();
  const found = PASS_CARD_DESIGNS.find((d) => d.id === mapped);
  if (!found) return 'OBSIDIAN_TITANIUM';
  if (found.seasonalNewYear && !isNewYearActive) {
    return 'OBSIDIAN_TITANIUM';
  }
  return found.id;
}

export function getVisiblePassDesigns(
  isNewYearActive: boolean
): PassCardDesignItem[] {
  return PASS_CARD_DESIGNS.filter((d) => !d.seasonalNewYear || isNewYearActive);
}
