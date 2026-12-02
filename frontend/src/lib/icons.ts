/*
 * Icon registry. Templates use <i data-lucide="shield-check"></i>; only the
 * icons listed here end up in the bundle.
 */
import {
  createIcons,
  Activity, ArrowRight, ArrowUpRight, BadgeCheck, Ban, BookOpen, Braces, Bug, CalendarClock, ChartColumn, Check,
  ChevronDown, ChevronLeft, ChevronRight, ChevronUp, CircleCheck, CircleHelp, CircleX, Clock, CloudUpload, Code,
  Columns2, Contrast, Copy, Cpu, Database, Download, Eraser, ExternalLink, Eye, EyeOff, File, FileCheck, FileLock2,
  FileSearch, FileText, FileWarning, FileX, Files, Fingerprint, Flag, Flame, Gauge, Globe, HardDrive, Hash, Heart,
  Highlighter, History, Image, Inbox, Info, KeyRound, Languages, Layers, LayoutDashboard, Link, Link2, ListFilter,
  LoaderCircle, Lock, LockOpen, LogOut, Maximize, Menu, MessageSquare, Minimize, Minus, Monitor, Moon,
  MousePointerClick, Network, PanelLeft, PanelRight, Paperclip, Pencil, Plus, Power, Printer, QrCode, Radar,
  RefreshCw, RotateCw, Scan, ScanSearch, ScrollText, Search, Server, Settings, Share2, Shield, ShieldAlert,
  ShieldBan, ShieldCheck, ShieldX, Siren, SlidersHorizontal, Smartphone, Sparkles, Strikethrough, Sun, Tags,
  Timer, Trash2, TriangleAlert, Type, Underline, Upload, UserCheck, UserPlus, UserX, Users, WandSparkles, X,
  Zap, ZoomIn, ZoomOut, ArrowLeft, UserCog, CircleAlert, LogIn, Save, Play, LockKeyhole, Keyboard, Hourglass,
  ServerCrash, Cookie, FileQuestion,
} from 'lucide';

const icons = {
  Activity, ArrowRight, ArrowUpRight, BadgeCheck, Ban, BookOpen, Braces, Bug, CalendarClock, ChartColumn, Check,
  ChevronDown, ChevronLeft, ChevronRight, ChevronUp, CircleCheck, CircleHelp, CircleX, Clock, CloudUpload, Code,
  Columns2, Contrast, Copy, Cpu, Database, Download, Eraser, ExternalLink, Eye, EyeOff, File, FileCheck, FileLock2,
  FileSearch, FileText, FileWarning, FileX, Files, Fingerprint, Flag, Flame, Gauge, Globe, HardDrive, Hash, Heart,
  Highlighter, History, Image, Inbox, Info, KeyRound, Languages, Layers, LayoutDashboard, Link, Link2, ListFilter,
  LoaderCircle, Lock, LockOpen, LogOut, Maximize, Menu, MessageSquare, Minimize, Minus, Monitor, Moon,
  MousePointerClick, Network, PanelLeft, PanelRight, Paperclip, Pencil, Plus, Power, Printer, QrCode, Radar,
  RefreshCw, RotateCw, Scan, ScanSearch, ScrollText, Search, Server, Settings, Share2, Shield, ShieldAlert,
  ShieldBan, ShieldCheck, ShieldX, Siren, SlidersHorizontal, Smartphone, Sparkles, Strikethrough, Sun, Tags,
  Timer, Trash2, TriangleAlert, Type, Underline, Upload, UserCheck, UserPlus, UserX, Users, WandSparkles, X,
  Zap, ZoomIn, ZoomOut, ArrowLeft, UserCog, CircleAlert, LogIn, Save, Play, LockKeyhole, Keyboard, Hourglass,
  ServerCrash, Cookie, FileQuestion,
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
