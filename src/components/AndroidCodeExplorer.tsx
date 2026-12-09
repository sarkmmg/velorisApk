import React, { useEffect, useMemo, useState } from 'react';
import { Check, Copy, Download, FileCode2, FolderOpen } from 'lucide-react';
import { AppLocale, STRINGS } from '../lib/i18n';

interface AndroidFileItem {
  path: string;
  content: string;
}

interface AndroidCodeExplorerProps {
  locale: AppLocale;
}

function getFileGroup(filePath: string): string {
  if (filePath.includes('/ui/')) return 'ui/';
  if (filePath.includes('/ble/')) return 'ble/';
  if (filePath.includes('/server/')) return 'server/';
  if (filePath.includes('/telemetry/')) return 'telemetry/';
  if (filePath.includes('/data/')) return 'data/';
  if (filePath.includes('/proto/')) return 'proto/';
  if (filePath.includes('/test/')) return 'test/';
  if (filePath.includes('/res/')) return 'res/';
  if (filePath.startsWith('.github/')) return 'CI (GitHub Actions)';
  return 'Gradle & Root';
}

export const AndroidCodeExplorer: React.FC<AndroidCodeExplorerProps> = ({ locale }) => {
  const t = STRINGS[locale];
  const [files, setFiles] = useState<AndroidFileItem[]>([]);
  const [selectedPath, setSelectedPath] = useState<string>('');
  const [searchQuery, setSearchQuery] = useState<string>('');
  const [loading, setLoading] = useState<boolean>(true);
  const [error, setError] = useState<string | null>(null);
  const [copied, setCopied] = useState<boolean>(false);

  useEffect(() => {
    let active = true;
    setLoading(true);
    fetch('/api/android-files')
      .then((res) => {
        if (!res.ok) throw new Error(`HTTP ${res.status}`);
        return res.json();
      })
      .then((data: { files: AndroidFileItem[] }) => {
        if (!active) return;
        setFiles(data.files);
        const defaultFile =
          data.files.find((f) => f.path.endsWith('ble/TeslaBleClient.kt')) ?? data.files[0];
        if (defaultFile) setSelectedPath(defaultFile.path);
        setLoading(false);
      })
      .catch(() => {
        if (!active) return;
        setError('Could not load Android project files');
        setLoading(false);
      });
    return () => {
      active = false;
    };
  }, []);

  const filteredFiles = useMemo(() => {
    const q = searchQuery.trim().toLowerCase();
    if (!q) return files;
    return files.filter((f) => f.path.toLowerCase().includes(q));
  }, [files, searchQuery]);

  const grouped = useMemo(() => {
    const order = ['ui/', 'ble/', 'server/', 'telemetry/', 'data/', 'proto/', 'test/', 'res/', 'CI (GitHub Actions)', 'Gradle & Root'];
    const map = new Map<string, AndroidFileItem[]>();
    order.forEach((g) => map.set(g, []));
    filteredFiles.forEach((file) => {
      const g = getFileGroup(file.path);
      map.get(g)?.push(file);
    });
    return Array.from(map.entries()).filter(([, items]) => items.length > 0);
  }, [filteredFiles]);

  const activeFile = files.find((f) => f.path === selectedPath);

  const handleCopy = async () => {
    if (!activeFile) return;
    await navigator.clipboard.writeText(activeFile.content);
    setCopied(true);
    window.setTimeout(() => setCopied(false), 1800);
  };

  if (loading) {
    return (
      <div className="rounded-2xl border border-zinc-800 bg-[#111114] p-8 text-sm text-zinc-400">
        {locale === 'ka' ? 'იტვირთება Android პროექტის ფაილები...' : 'Loading Android project files...'}
      </div>
    );
  }

  if (error) {
    return (
      <div className="rounded-2xl border border-red-900/60 bg-[#111114] p-8 text-sm text-red-400">
        {error}
      </div>
    );
  }

  return (
    <div className="grid grid-cols-1 lg:grid-cols-12 gap-6 items-start">
      {/* File Tree Sidebar */}
      <aside className="lg:col-span-4 rounded-2xl border border-zinc-800 bg-[#111114] p-4 space-y-4">
        <div className="flex items-center justify-between gap-2">
          <div className="flex items-center gap-2 text-sm font-semibold text-zinc-100">
            <FolderOpen className="w-4 h-4 text-red-500" />
            <span>android-project</span>
          </div>
          <span className="text-xs font-mono text-zinc-400 tabular-nums">{files.length} files</span>
        </div>

        <div>
          <label htmlFor="file-filter-input" className="sr-only">
            Filter Android files
          </label>
          <input
            id="file-filter-input"
            type="text"
            value={searchQuery}
            onChange={(e) => setSearchQuery(e.target.value)}
            placeholder={locale === 'ka' ? 'ფაილის ძებნა...' : 'Filter files...'}
            className="w-full rounded-xl border border-zinc-800 bg-[#09090B] px-3 py-2 text-sm text-zinc-100 placeholder:text-zinc-500 focus:outline-none focus:border-red-600"
          />
        </div>

        <div className="max-h-[540px] overflow-y-auto space-y-4 pr-1">
          {grouped.map(([groupName, groupFiles]) => (
            <div key={groupName} className="space-y-1">
              <div className="px-2 text-xs font-mono font-medium text-zinc-500">{groupName}</div>
              {groupFiles.map((file) => {
                const shortName = file.path.split('/').pop() ?? file.path;
                const isSelected = file.path === selectedPath;
                return (
                  <button
                    key={file.path}
                    type="button"
                    onClick={() => setSelectedPath(file.path)}
                    className={`w-full text-left flex items-center gap-2 rounded-lg px-2.5 py-2 text-xs font-mono transition-colors min-h-[40px] ${
                      isSelected
                        ? 'bg-red-600/15 text-red-300 border border-red-600/40'
                        : 'text-zinc-300 hover:bg-zinc-900 border border-transparent'
                    }`}
                    title={file.path}
                  >
                    <FileCode2 className="w-3.5 h-3.5 shrink-0 text-zinc-500" />
                    <span className="truncate">{shortName}</span>
                  </button>
                );
              })}
            </div>
          ))}
        </div>
      </aside>

      {/* Code Viewer */}
      <section className="lg:col-span-8 rounded-2xl border border-zinc-800 bg-[#111114] overflow-hidden">
        <div className="flex flex-wrap items-center justify-between gap-3 px-5 py-3.5 border-b border-zinc-800">
          <span className="font-mono text-xs text-zinc-300 truncate">{activeFile?.path}</span>
          <div className="flex items-center gap-2 shrink-0">
            <button
              type="button"
              onClick={handleCopy}
              className="inline-flex items-center gap-1.5 rounded-lg border border-zinc-700 bg-[#09090B] px-3 py-1.5 text-xs font-medium text-zinc-200 hover:border-zinc-500 transition-colors min-h-[36px] whitespace-nowrap"
            >
              {copied ? <Check className="w-3.5 h-3.5 text-emerald-500" /> : <Copy className="w-3.5 h-3.5" />}
              <span>{copied ? t.copied : t.copyFile}</span>
            </button>
            <a
              href="/api/android-project.zip"
              download="TeslaMedia-Android.zip"
              className="inline-flex items-center gap-1.5 rounded-lg bg-red-600 px-3 py-1.5 text-xs font-medium text-white hover:bg-red-700 transition-colors min-h-[36px] whitespace-nowrap"
            >
              <Download className="w-3.5 h-3.5" />
              <span>ZIP</span>
            </a>
          </div>
        </div>

        <pre
          data-testid="android-code-viewer"
          className="p-5 font-mono text-xs text-zinc-200 overflow-x-auto max-h-[600px] overflow-y-auto leading-relaxed bg-[#09090B]"
        >
          <code>{activeFile?.content ?? ''}</code>
        </pre>
      </section>
    </div>
  );
};
