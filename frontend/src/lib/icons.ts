/*
 * Icon registry. Templates use <i data-lucide="shield-check"></i>; only the
 * icons listed here end up in the bundle.
 */
import {
  createIcons,
  Activity, ArrowRight, ArrowUpRight, BadgeCheck, Ban, BookOpen, Braces, Bug, CalendarClock, ChartColumn, Check,
  ChevronDown, ChevronLeft, ChevronRight, ChevronUp, CircleCheck, CircleHelp, CircleX, Clock, CloudUpload, Code,
  Columns2, Contrast, Copy, Cpu, Database, Download, Eraser, ExternalLink, Eye, EyeOff, File, FileCheck, FileLock2,
  FileSearch, FileText, FileWarning, FileX, Files, Fingerprint, Flag, Flame, Gauge, GitFork, Globe, HardDrive, Hash, Heart,
  Highlighter, History, Image, Inbox, KeyRound, Languages, Layers, LayoutDashboard, Link, Link2, ListFilter,
  LoaderCircle, Lock, LockOpen, LogOut, Maximize, Menu, MessageSquare, Minimize, Minus, Monitor, Moon,
  MousePointerClick, Network, PanelLeft, PanelRight, Paperclip, Pencil, Plus, Power, Printer, QrCode, Radar,
  RefreshCw, RotateCw, Scan, ScanSearch, ScrollText, Search, Server, Settings, Share2, Shield, ShieldAlert,
  ShieldBan, ShieldCheck, ShieldX, Siren, SlidersHorizontal, Smartphone, Sparkles, Strikethrough, Sun, Tablet, Tags,
  Timer, Trash2, TriangleAlert, Type, Underline, Upload, UserCheck, UserPlus, UserRound, UserRoundCog, UserX, Users, WandSparkles,
  Zap, ZoomIn, ZoomOut, ArrowLeft, UserCog, CircleAlert, LogIn, Save, Play, LockKeyhole, Keyboard, Hourglass,
  ServerCrash, Cookie, FileQuestion, Ellipsis, Presentation, Camera, LayoutGrid, Undo2, Baseline, SunMoon, TextCursorInput, Clapperboard, Pipette, Skull, Terminal, SquareTerminal,
} from 'lucide';

/*
 * The check and cross marks match the rest of Despical's sites: filled
 * GitHub Octicon shapes (check-16 and x-12) scaled onto Lucide's 24px grid.
 */
type IconNode = typeof Check;

const Tick: IconNode = [[
  'path',
  {
    d: 'M13.78 4.22a.75.75 0 0 1 0 1.06l-7.25 7.25a.75.75 0 0 1-1.06 0L2.22 9.28a.751.751 0 0 1 .018-1.042.751.751 0 0 1 1.042-.018L6 10.94l6.72-6.72a.75.75 0 0 1 1.06 0Z',
    transform: 'scale(1.5)',
    fill: 'currentColor',
    stroke: 'none',
  },
]];

const Cross: IconNode = [[
  'path',
  {
    d: 'M2.22 2.22a.749.749 0 0 1 1.06 0L6 4.939 8.72 2.22a.749.749 0 1 1 1.06 1.06L7.061 6 9.78 8.72a.749.749 0 1 1-1.06 1.06L6 7.061 3.28 9.78a.749.749 0 1 1-1.06-1.06L4.939 6 2.22 3.28a.749.749 0 0 1 0-1.06Z',
    transform: 'translate(1 1) scale(1.8333)',
    fill: 'currentColor',
    stroke: 'none',
  },
]];

const InfoMark: IconNode = [[
  'path',
  {
    d: 'M0 8a8 8 0 1 1 16 0A8 8 0 0 1 0 8Zm8-6.5a6.5 6.5 0 1 0 0 13 6.5 6.5 0 0 0 0-13ZM6.5 7.75A.75.75 0 0 1 7.25 7h1a.75.75 0 0 1 .75.75v2.75h.25a.75.75 0 0 1 0 1.5h-2a.75.75 0 0 1 0-1.5h.25v-2h-.25a.75.75 0 0 1-.75-.75ZM8 6a1 1 0 1 1 0-2 1 1 0 0 1 0 2Z',
    transform: 'scale(1.5)',
    fill: 'currentColor',
    stroke: 'none',
  },
]];

const icons = {
  Activity, ArrowRight, ArrowUpRight, BadgeCheck, Ban, BookOpen, Braces, Bug, CalendarClock, ChartColumn, Check: Tick,
  ChevronDown, ChevronLeft, ChevronRight, ChevronUp, CircleCheck, CircleHelp, CircleX, Clock, CloudUpload, Code,
  Columns2, Contrast, Copy, Cpu, Database, Download, Eraser, ExternalLink, Eye, EyeOff, File, FileCheck, FileLock2,
  FileSearch, FileText, FileWarning, FileX, Files, Fingerprint, Flag, Flame, Gauge, GitFork, Globe, HardDrive, Hash, Heart,
  Highlighter, History, Image, Inbox, Info: InfoMark, KeyRound, Languages, Layers, LayoutDashboard, Link, Link2, ListFilter,
  LoaderCircle, Lock, LockOpen, LogOut, Maximize, Menu, MessageSquare, Minimize, Minus, Monitor, Moon,
  MousePointerClick, Network, PanelLeft, PanelRight, Paperclip, Pencil, Plus, Power, Printer, QrCode, Radar,
  RefreshCw, RotateCw, Scan, ScanSearch, ScrollText, Search, Server, Settings, Share2, Shield, ShieldAlert,
  ShieldBan, ShieldCheck, ShieldX, Siren, SlidersHorizontal, Smartphone, Sparkles, Strikethrough, Sun, Tablet, Tags,
  Timer, Trash2, TriangleAlert, Type, Underline, Upload, UserCheck, UserPlus, UserRound, UserRoundCog, UserX, Users, WandSparkles, X: Cross, Terminal, SquareTerminal,
  Zap, ZoomIn, ZoomOut, ArrowLeft, UserCog, CircleAlert, LogIn, Save, Play, LockKeyhole, Keyboard, Hourglass,
  ServerCrash, Cookie, FileQuestion, Ellipsis, Presentation, Camera, LayoutGrid, Undo2, Baseline, SunMoon, TextCursorInput, Clapperboard, Pipette, Skull,
};

export function renderIcons(root: Document | Element = document): void {
  createIcons({
    icons,
    root: root as Element,
    attrs: { 'stroke-width': '1.75', 'aria-hidden': 'true' },
  });
}

/**
 * Builds an icon element on the fly, e.g. for buttons created in JavaScript.
 */
export function icon(name: string, className = 'size-4'): HTMLElement {
  const element = document.createElement('i');
  element.dataset.lucide = name;
  element.className = className;
  return element;
}
