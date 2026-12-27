/// <reference types="vite/client" />

interface ImportMetaEnv {
  /** 看板与事件接口前缀；留空时走同源（开发环境由 Vite 代理 /api） */
  readonly VITE_API_BASE_URL?: string;
  /** 仅当值为 "true" 时注册 /simulator（测试构建开启，生产构建关闭） */
  readonly VITE_ENABLE_SIMULATOR?: string;
}

interface ImportMeta {
  readonly env: ImportMetaEnv;
}
