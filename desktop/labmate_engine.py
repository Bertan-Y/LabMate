import os
import sys

_CURRENT_DIR = os.path.dirname(os.path.abspath(__file__))
_PARENT_DIR = os.path.dirname(_CURRENT_DIR)
if _CURRENT_DIR not in sys.path:
    sys.path.insert(0, _CURRENT_DIR)
if _PARENT_DIR not in sys.path:
    sys.path.insert(1, _PARENT_DIR)

import time
import json
import threading
import uuid
import psutil
import mali_core
from collections import OrderedDict
from typing import List, Dict, Optional, Any
from dataclasses import dataclass, asdict, field

print("[DEBUG] LabMate Engine Loading: v2.1 - Extreme Horizon (3B - 16K Scope)")

# Lazy imports will be handled inside classes to save RAM at startup

@dataclass
class ChatMessage:
    role: str # 'user', 'assistant', 'system'
    content: str
    timestamp: float = field(default_factory=time.time)

class LLMRunner:
    _last_logged_cfg = None
    _cfg_log_lock = threading.Lock()

    def __init__(self, model_path: str, llm_settings: dict = None):
        self.model_path = model_path

        # ── Dinamik Parametreler — ayarlar.json köprüsü ──────────────────
        cfg = llm_settings or {}
        raw_n_ctx = cfg.get("n_ctx", cfg.get("llm_n_ctx", 4096))
        self.n_ctx        = 4096 if (not raw_n_ctx or raw_n_ctx == 16384) else int(raw_n_ctx)
        self.n_gpu_layers = int(cfg.get("n_gpu_layers", cfg.get("llm_n_gpu_layers", 0)))
        self.n_batch      = int(cfg.get("n_batch", cfg.get("llm_n_batch", 512)))
        self.min_ram_mb   = int(cfg.get("min_ram_mb", cfg.get("llm_min_ram_mb", 512)))

        # Thread sayısı: Core Ultra P-core dostu varsayılan 4
        user_threads = int(cfg.get("n_threads", cfg.get("llm_n_threads", 0)) or 0)
        if user_threads > 0:
            self.n_threads = user_threads
        else:
            self.n_threads = min(4, max(1, (os.cpu_count() or 4)))

        user_threads_batch = int(cfg.get("n_threads_batch", cfg.get("llm_n_threads_batch", 0)) or 0)
        if user_threads_batch > 0:
            self.n_threads_batch = user_threads_batch
        else:
            self.n_threads_batch = min(8, max(2, os.cpu_count() or 4))

        self.model = None  # Lazy loaded
        self.last_used = 0
        self.ttl = 600  # 10 minutes
        self.lock = threading.Lock()
        self._unload_timer = None

        cfg_sig = (self.n_ctx, self.n_gpu_layers, self.n_threads, self.n_batch, self.min_ram_mb)
        with LLMRunner._cfg_log_lock:
            if LLMRunner._last_logged_cfg != cfg_sig:
                LLMRunner._last_logged_cfg = cfg_sig
                print(f"[LabMate] LLMRunner yapılandırıldı: n_ctx={self.n_ctx}, "
                      f"n_gpu_layers={self.n_gpu_layers}, n_threads={self.n_threads}, "
                      f"n_batch={self.n_batch}, min_ram_mb={self.min_ram_mb}")

    def _unload_model(self):
        with self.lock:
            if self.model:
                print(f"[LabMate] Unloading model from RAM (TTL {self.ttl}s reached)")
                del self.model
                self.model = None
            self._unload_timer = None

    def _reset_ttl(self):
        if self._unload_timer:
            self._unload_timer.cancel()
        self._unload_timer = threading.Timer(self.ttl, self._unload_model)
        self._unload_timer.daemon = True
        self._unload_timer.start()

    # ── RAM Kontrol Mekanizması ──────────────────────────────────────────
    def check_ram(self) -> tuple:
        """Boş RAM'i kontrol eder.
        Returns: (yeterli_mi: bool, bos_ram_mb: float, gerekli_mb: float)
        """
        mem = psutil.virtual_memory()
        available_mb = mem.available / (1024 * 1024)

        # Model dosya boyutunu tahmin olarak kullan
        # GGUF mmap ile yaklaşık %100-120 dosya boyutu kadar RAM gerekir
        required_mb = self.min_ram_mb
        if os.path.exists(self.model_path):
            file_size_mb = os.path.getsize(self.model_path) / (1024 * 1024)
            required_mb = max(required_mb, file_size_mb * 1.15)  # %15 güvenlik payı

        return (available_mb >= required_mb, available_mb, required_mb)

    def load_model(self) -> str:
        """Model yükler.
        Returns:
            'OK'                          — başarılı
            'FILE_NOT_FOUND'              — model dosyası bulunamadı
            'INSUFFICIENT_RAM|avail|req'  — yetersiz bellek
            'LOAD_ERROR|mesaj'            — diğer hatalar
        """
        with self.lock:
            if self.model is not None:
                self._reset_ttl()
                return "OK"

            if not os.path.exists(self.model_path):
                print(f"[LabMate] Model file not found: {self.model_path}")
                return "FILE_NOT_FOUND"

            # ── RAM Kontrolü ─────────────────────────────────────────────
            ram_ok, available, required = self.check_ram()
            if not ram_ok:
                print(f"[LabMate] ⚠ Yetersiz Bellek! Boş: {available:.0f} MB, Gerekli: {required:.0f} MB")
                return f"INSUFFICIENT_RAM|{available:.0f}|{required:.0f}"

            try:
                from llama_cpp import Llama

                print(f"[LabMate] Loading model: {os.path.basename(self.model_path)} "
                      f"(threads={self.n_threads}, threads_batch={self.n_threads_batch}, "
                      f"gpu_layers={self.n_gpu_layers}, ctx={self.n_ctx})")
                llama_kwargs = dict(
                    model_path=self.model_path,
                    n_ctx=self.n_ctx,
                    n_batch=self.n_batch,
                    n_threads=self.n_threads,
                    n_threads_batch=self.n_threads_batch,
                    n_gpu_layers=self.n_gpu_layers,
                    use_mmap=True,
                    use_mlock=False,
                    flash_attn=True,
                    verbose=False,
                )
                try:
                    self.model = Llama(**llama_kwargs)
                except TypeError:
                    llama_kwargs.pop("flash_attn", None)
                    llama_kwargs.pop("n_threads_batch", None)
                    self.model = Llama(**llama_kwargs)
                self._reset_ttl()
                return "OK"
            except Exception as e:
                print(f"[LabMate] Error loading model: {e}")
                return f"LOAD_ERROR|{e}"

    def generate_stream(self, prompt: str, system_prompt: str = "", history: list = None, worker=None):
        load_status = self.load_model()
        if load_status != "OK":
            yield f"ERROR: Model could not be loaded ({load_status})."
            return

        messages = [
            {"role": "system", "content": system_prompt}
        ]
        
        # Add history if provided (list of dicts with role and content)
        if history:
            messages.extend(history)
            
        anti_loop_suffix = "\n\n(ÖNEMLİ KURAL: Lütfen önceki cevaplardaki aptalca yapay zeka şablonlarını ve devrik/hatalı Türkçe çevirilerini ('hangi ... toplanmış olduğunu belirliyor musunuz' gibi) KESİNLİKLE GÖZARDI EDİN. Son derece akıcı, profesyonel ve C2 Akademik Türkçe dilinde cevap verin! SAKIN dosya, lokasyon vb. soruları tekrar sormayın. Doğrudan hedef odaklı amaca uygun test kurun.)"
        messages.append({"role": "user", "content": prompt + anti_loop_suffix})

        try:
            with self.lock:
                self.last_used = time.time()
                stream = self.model.create_chat_completion(
                    messages=messages,
                    max_tokens=-1, # Unlimited within context
                    temperature=0.3, # Allow some creativity for deep insights
                    top_p=0.9,
                    stream=True
                )
                for chunk in stream:
                    if worker and getattr(worker, 'is_cancelled', False):
                        yield "\n\n(Kullanıcı tarafından iptal edildi ⏹)"
                        break
                    delta = chunk['choices'][0].get('delta', {})
                    if 'content' in delta:
                        yield delta['content']
                self.last_used = time.time()
        except Exception as e:
            yield f"\n⚠️ Hata: {str(e)}"

    def generate(self, prompt: str, system_prompt: str = "", max_tokens: int = 512) -> str:
        load_status = self.load_model()
        if load_status != "OK":
            return f"ERROR: Model could not be loaded ({load_status})."

        self.last_used = time.time()
        self._reset_ttl()

        messages = []
        if system_prompt:
            messages.append({"role": "system", "content": system_prompt})
        messages.append({"role": "user", "content": prompt})

        try:
            with self.lock:
                try:
                    try:
                        output = self.model.create_chat_completion(
                            messages=messages,
                            max_tokens=max_tokens,
                            temperature=0.2,
                            top_p=0.85,
                            repeat_penalty=1.18,
                            frequency_penalty=0.25,
                            presence_penalty=0.15,
                        )
                    except TypeError:
                        output = self.model.create_chat_completion(
                            messages=messages,
                            max_tokens=max_tokens,
                            temperature=0.2,
                            top_p=0.85,
                            repeat_penalty=1.18,
                        )
                    content = output["choices"][0]["message"].get("content") or ""
                    return content.strip()
                except Exception as chat_err:
                    print(f"[LabMate] create_chat_completion fallback ({chat_err})")
                    # ChatML fallback for models without chat_template metadata
                    if system_prompt:
                        full_prompt = f"<|im_start|>system\n{system_prompt}<|im_end|>\n<|im_start|>user\n{prompt}<|im_end|>\n<|im_start|>assistant\n"
                    else:
                        full_prompt = f"<|im_start|>user\n{prompt}<|im_end|>\n<|im_start|>assistant\n"
                    output = self.model(
                        full_prompt,
                        max_tokens=max_tokens,
                        temperature=0.2,
                        top_p=0.85,
                        repeat_penalty=1.18,
                        stop=["<|im_end|>", "<|im_start|>", "User:", "Assistant:"],
                        echo=False,
                    )
                    return output["choices"][0]["text"].strip()
        except Exception as e:
            return f"ERROR during inference: {e}"

class RAGManager:
    _MAX_CLIENT_CACHE = 8
    _MAX_ODT_XML_BYTES = 20 * 1024 * 1024  # 20 MB

    def __init__(self, db_root: str):
        self.db_root = db_root
        self.current_project_id = "global"
        self.client = None
        self.collection = None
        self.embedding_model = None
        self.text_splitter = None
        self._lock = threading.RLock()
        self._client_cache: OrderedDict = OrderedDict()

    @staticmethod
    def _validate_project_id_str(project_id: str) -> str:
        if not isinstance(project_id, str) or not project_id.strip():
            raise ValueError("Geçersiz project_id")
        if ".." in project_id or "/" in project_id or "\\" in project_id or "\x00" in project_id:
            raise ValueError(f"Güvensiz project_id (path traversal reddedildi): {project_id!r}")
        return project_id

    def _resolve_project_db_path(self, project_id: str) -> str:
        self._validate_project_id_str(project_id)
        root_real = os.path.realpath(self.db_root)
        candidate = os.path.join(self.db_root, f"brain_{project_id}")
        target_real = os.path.realpath(candidate)
        if os.path.normcase(os.path.commonpath([root_real, target_real])) != os.path.normcase(root_real) or os.path.normcase(target_real) == os.path.normcase(root_real):
            raise ValueError(f"Güvensiz project_id yolu: {project_id!r}")
        return candidate

    def _get_or_create_client(self, db_path: str):
        import chromadb
        norm_key = os.path.normcase(os.path.realpath(db_path))
        with self._lock:
            if norm_key in self._client_cache:
                self._client_cache.move_to_end(norm_key)
                return self._client_cache[norm_key]
            while len(self._client_cache) >= self._MAX_CLIENT_CACHE:
                _, evicted_client = self._client_cache.popitem(last=False)
                try:
                    if hasattr(evicted_client, "_system") and evicted_client._system is not None:
                        evicted_client._system.stop()
                except Exception:
                    pass
            client = chromadb.PersistentClient(path=db_path)
            self._client_cache[norm_key] = client
            return client

    def set_project(self, project_id: str):
        """Switch to a project-specific vector database"""
        project_db_path = self._resolve_project_db_path(project_id)
        with self._lock:
            if self.current_project_id == project_id and self.client:
                return

            self.current_project_id = project_id
            # Reset client to point to the new project-specific path
            os.makedirs(project_db_path, exist_ok=True)

            try:
                self.client = self._get_or_create_client(project_db_path)
                self.collection = self.client.get_or_create_collection(name=f"darwin_{project_id}")
                print(f"[LabMate] Switched to Project Brain: {project_id}")
            except Exception as e:
                print(f"[LabMate] Error switching brain: {e}")

    def _ensure_dependencies(self):
        with self._lock:
            try:
                if self.client is None:
                    # Default to global if no project set
                    project_db_path = self._resolve_project_db_path(self.current_project_id)
                    os.makedirs(project_db_path, exist_ok=True)
                    self.client = self._get_or_create_client(project_db_path)
                    self.collection = self.client.get_or_create_collection(name=f"darwin_{self.current_project_id}")

                if self.embedding_model is None:
                    from sentence_transformers import SentenceTransformer
                    self.embedding_model = SentenceTransformer('all-MiniLM-L6-v2')

                if self.text_splitter is None:
                    from langchain_text_splitters import RecursiveCharacterTextSplitter
                    self.text_splitter = RecursiveCharacterTextSplitter(chunk_size=1000, chunk_overlap=100)
            except Exception as e:
                print(f"[LabMate] Error loading dependencies: {e}")

    def add_file(self, file_path: str, ai_runner=None, progress_callback=None):
        """Parse and index a file based on its extension"""
        self._ensure_dependencies()
        if not os.path.exists(file_path): return
        ext = os.path.splitext(file_path)[1].lower()
        
        try:
            if ext in ['.xlsx', '.xls', '.csv']:
                import pandas as pd
                if ext == '.csv': df = pd.read_csv(file_path)
                else: df = pd.read_excel(file_path)
                
                content = f"Dosya: {os.path.basename(file_path)}\nİçerik Özeti:\n{df.head(10).to_string()}\n"
                content += f"Sütunlar: {', '.join(df.columns)}\n"
                content += f"Toplam Satır: {len(df)}\n"
                self.add_document(content, {"source": file_path, "type": "data_table"})
            elif ext in ['.txt', '.md', '.log']:
                with open(file_path, 'r', encoding='utf-8', errors='ignore') as f:
                    content = f.read()
                self.add_document(content, {"source": file_path, "type": "text"}, ai_runner)
            elif ext == '.pdf':
                try:
                    content_parts = []
                    used_fitz = False
                    try:
                        import fitz
                        used_fitz = True
                        with fitz.open(file_path) as doc:
                            total_pages = len(doc)
                            for i, page in enumerate(doc):
                                if progress_callback:
                                    progress_callback(f"PDF okunuyor (Sayfa {i+1}/{total_pages})...")
                                page_text = (page.get_text("text") or "").strip()
                                if page_text:
                                    content_parts.append(page_text)
                                else:
                                    try:
                                        import pytesseract
                                        from PIL import Image
                                        if progress_callback:
                                            progress_callback(f"PDF taranıyor (Sayfa {i+1}/{total_pages})...")
                                        pix = page.get_pixmap()
                                        mode = "RGBA" if pix.alpha else "RGB"
                                        img = Image.frombytes(mode, [pix.width, pix.height], pix.samples)
                                        try:
                                            ocr_text = pytesseract.image_to_string(img)
                                            if ocr_text:
                                                content_parts.append(ocr_text)
                                        finally:
                                            img.close()
                                    except ImportError:
                                        pass
                    except ImportError:
                        used_fitz = False

                    if not used_fitz:
                        import pytesseract
                        from pdf2image import convert_from_path, pdfinfo_from_path
                        if progress_callback:
                            progress_callback("PDF sayfalara ayrılıyor...")
                        info = pdfinfo_from_path(file_path)
                        total_pages = int(info.get("Pages", 0))
                        for p in range(1, total_pages + 1):
                            if progress_callback:
                                progress_callback(f"PDF taranıyor (Sayfa {p}/{total_pages})...")
                            page_imgs = convert_from_path(file_path, first_page=p, last_page=p)
                            for img in page_imgs:
                                try:
                                    text = pytesseract.image_to_string(img)
                                    content_parts.append(text)
                                finally:
                                    img.close()

                    content = "\n".join(content_parts)
                    if len(content.strip()) > 50:
                        self.add_document(f"PDF Dosyası (OCR): {os.path.basename(file_path)}\n{content}", {"source": file_path, "type": "pdf"}, ai_runner)
                except ImportError:
                    print("[LabMate] Please run: pip install PyMuPDF pytesseract pdf2image")
                except Exception as e:
                    print(f"[LabMate] PDF OCR hatası: {e}")
            elif ext in ['.png', '.jpg', '.jpeg']:
                try:
                    import pytesseract
                    from PIL import Image
                    if progress_callback: progress_callback("Görsel OCR ile okunuyor...")
                    with Image.open(file_path) as img:
                        content = pytesseract.image_to_string(img)
                    if len(content.strip()) > 10:
                        self.add_document(f"Görsel Belgesi: {os.path.basename(file_path)}\n{content}", {"source": file_path, "type": "image"}, ai_runner)
                except ImportError:
                    print("[LabMate] Please run: pip install pytesseract Pillow")
                except Exception as e:
                    print(f"[LabMate] Resim OCR hatası: {e}")
            elif ext in ['.doc', '.docx']:
                try:
                    import docx
                    doc = docx.Document(file_path)
                    content = "\n".join([para.text for para in doc.paragraphs])
                    if len(content.strip()) > 50:
                        self.add_document(f"Word Dosyası: {os.path.basename(file_path)}\n{content}", {"source": file_path, "type": "word"}, ai_runner)
                except ImportError:
                    print("[LabMate] Please run: pip install python-docx to support Word docs")
            elif ext == '.odt':
                try:
                    import zipfile
                    with zipfile.ZipFile(file_path, 'r') as z:
                        info = z.getinfo('content.xml')
                        if info.file_size > self._MAX_ODT_XML_BYTES:
                            raise ValueError("ODT content.xml sıkıştırılmamış boyutu 20 MB sınırını aşıyor.")
                        content_xml = z.read('content.xml')
                    if len(content_xml) > self._MAX_ODT_XML_BYTES:
                        raise ValueError("ODT content.xml boyutu 20 MB sınırını aşıyor.")
                    xml_lower = content_xml.lower()
                    if b"<!doctype" in xml_lower or b"<!entity" in xml_lower:
                        raise ValueError("Güvensiz XML yapısı reddedildi (DOCTYPE/ENTITY yasak).")
                    try:
                        from defusedxml import ElementTree as SafeET
                        root = SafeET.fromstring(content_xml)
                    except ImportError:
                        from xml.etree import ElementTree as ET
                        root = ET.fromstring(content_xml)
                    content_parts = []
                    for elem in root.iter():
                        if elem.text:
                            content_parts.append(str(elem.text))
                    content = " ".join(content_parts)
                    
                    if len(content.strip()) > 50:
                        self.add_document(f"ODT Belgesi: {os.path.basename(file_path)}\n{content.strip()}", {"source": file_path, "type": "odt"}, ai_runner)
                except Exception as odte:
                    print(f"[LabMate] ODT okuma hatası: {odte}")
        except Exception as e:
            print(f"[LabMate] Error indexing file {file_path}: {e}")

    def sync_global_docs(self, docs_dir: str):
        """Syncs all documents from a global directory into the brain_global collection with manifest caching."""
        docs_dir = os.path.abspath(docs_dir)
        if not os.path.exists(docs_dir):
            os.makedirs(docs_dir, exist_ok=True)
            return

        manifest_path = os.path.join(docs_dir, "manifest.json")
        manifest = {}
        if os.path.exists(manifest_path):
            try:
                with open(manifest_path, 'r', encoding='utf-8') as f:
                    manifest = json.load(f)
            except Exception as e: 
                print(f"[Darwin Global] Manifest load error: {e}")

        files = [f for f in os.listdir(docs_dir) if f != "manifest.json"]
        new_files = []
        for f in files:
            f_path = os.path.join(docs_dir, f)
            if not os.path.isfile(f_path): continue
            # Avoid backup files or temp files
            if f.startswith('.') or f.startswith('~'): continue
            
            mtime = str(os.path.getmtime(f_path))
            if manifest.get(f) != mtime:
                new_files.append((f, f_path, mtime))

        if not new_files:
            print("[Darwin Global] Kütüphane güncel. (No changes found in manifest)")
            return 

        with self._lock:
            # Switch to global collection temporarily
            original_project_id = self.current_project_id
            try:
                self.set_project("global")
                self._ensure_dependencies()
                for name, path, mtime in new_files:
                    print(f"[Darwin Global] Indexing new resource: {name}")
                    self.add_file(path)
                    manifest[name] = mtime
                
                # Save updated manifest
                with open(manifest_path, 'w', encoding='utf-8') as f:
                    json.dump(manifest, f, ensure_ascii=False, indent=2)
                print("[Darwin Global] Manifest updated successfully.")
            except Exception as e:
                print(f"[Darwin Global] Indexing error: {e}")
            finally:
                if original_project_id != "global":
                    self.set_project(original_project_id)

    def index_directory(self, dir_path: str):
        """Index all relevant files in a directory"""
        if not os.path.exists(dir_path): return
        valid_exts = ['.xlsx', '.xls', '.csv', '.txt', '.md', '.log', '.json']
        for root, _, files in os.walk(dir_path):
            for file in files:
                if any(file.lower().endswith(ext) for ext in valid_exts):
                    self.add_file(os.path.join(root, file))

    def add_document(self, text: str, metadata: dict = None, ai_runner=None):
        with self._lock:
            self._ensure_dependencies()
            if not self.collection: return
            metadata = dict(metadata) if metadata else {}
            
            # Akıllı Kategorizasyon Sistemi (Phase 8.1)
            category = "Genel Belge"
            if ai_runner and len(text.strip()) > 50:
                prompt = f"BELGE ÖZETİ:\n{text[:2000]}\n\nBu belgenin kategorisini (Örn: Proje Başvurusu, İstatistik Raporu, Toplantı Notu, Makale vb.) C2 Türkçe ile SADECE 2-3 KELİMELİK bir isim olarak yaz. Başka cümle kurma."
                try:
                    cat = ai_runner.generate(prompt, system_prompt="Sen belge kategorize eden bir uzmansın. Sadece belge türü adını (örn: Proje Başvurusu) üret.")
                    if cat and len(cat) < 50:
                        category = cat.strip().replace("[", "").replace("]", "").replace("\n", "")
                except Exception: pass
                
            metadata["category"] = category
            
            # Her RAG parçasına kategoriyi aşıla ki LLM belgenin doğasını bilsin
            is_global = "/brain_global_docs/" in metadata.get('source', '')
            tag = "KÜRESEL BİLGİ" if is_global else "PROJE VERİSİ"
            enhanced_text = f"[{tag}: {os.path.basename(metadata.get('source', 'Bilinmeyen Dosya'))} - {category}]\n{text}"
            
            chunks = self.text_splitter.split_text(enhanced_text)
            embeddings = self.embedding_model.encode(chunks).tolist()
            ids = [f"doc_{time.time()}_{i}" for i in range(len(chunks))]
            
            self.collection.add(
                embeddings=embeddings,
                documents=chunks,
                metadatas=[metadata] * len(chunks),
                ids=ids
            )

    def add_conversation_turn(self, user_msg: str, ai_msg: str):
        """Embeds a single conversation turn into the RAG brain as semantic episodic memory."""
        with self._lock:
            self._ensure_dependencies()
            if not self.collection: return
            
            # Sadece anlamlı ve özgün yanıtları kaydet (Kalıp cümleleri/dosya isteklerini atla)
            if "[DOSYA_SEC]" in ai_msg or len(ai_msg) < 40 or "Hangi dosyada çalışmamı" in ai_msg:
                return

            try:
                turn_text = f"Soru/Komut: {user_msg}\nDarwin Yanıt: {ai_msg}"
                embedding = self.embedding_model.encode([turn_text]).tolist()[0]
                turn_id = f"chat_{time.time()}"
                self.collection.add(
                    embeddings=[embedding],
                    documents=[turn_text],
                    metadatas=[{"source": "chat_history", "type": "conversation"}],
                    ids=[turn_id]
                )
            except Exception as e:
                print(f"[RAG] Konuşma hafızası eklenirken hata: {e}")

    def query(self, query_text: str, n_results: int = 3, filter_type: str = None) -> list:
        # Silence chromadb unless needed
        import logging
        logging.getLogger('chromadb').setLevel(logging.ERROR)
        
        with self._lock:
            self._ensure_dependencies()
            if not self.collection: return []
            
            try:
                query_embedding = self.embedding_model.encode([query_text]).tolist()
                where_clause = {"type": filter_type} if filter_type else None
                results = self.collection.query(
                    query_embeddings=query_embedding,
                    n_results=n_results,
                    where=where_clause
                )
                
                combined = []
                if results.get('documents') and results['documents'][0]:
                    docs = results['documents'][0]
                    metas = results['metadatas'][0] if results.get('metadatas') else [{} for _ in docs]
                    for i in range(len(docs)):
                        combined.append({
                            "content": docs[i],
                            "metadata": metas[i]
                        })
                    
                # Global Brain Default Knowledge
                if self.current_project_id != "global":
                    global_db_path = os.path.join(self.db_root, "brain_global")
                    if os.path.exists(global_db_path):
                        try:
                            global_client = self._get_or_create_client(global_db_path)
                            global_coll = global_client.get_collection(name="darwin_global")
                            g_res = global_coll.query(query_embeddings=query_embedding, n_results=2)
                            if g_res.get('documents') and g_res['documents'][0]:
                                g_docs = g_res['documents'][0]
                                g_metas = g_res['metadatas'][0] if g_res.get('metadatas') else [{} for _ in g_docs]
                                for i in range(len(g_docs)):
                                    combined.append({
                                        "content": g_docs[i],
                                        "metadata": g_metas[i]
                                    })
                        except Exception: pass
                    
                return combined
            except Exception as e:
                print(f"[LabMate] Query error: {e}")
                return []

    def cross_project_search(self, query_text: str, current_project_id: str) -> List[Dict]:
        """Search across all projects for relevant info (excluding current)"""
        with self._lock:
            self._ensure_dependencies()
            cross_res = []
            if not os.path.exists(self.db_root) or not self.embedding_model: return cross_res

            query_embedding = self.embedding_model.encode([query_text]).tolist()

            # List all brain directories
            for entry in os.listdir(self.db_root):
                if entry.startswith("brain_") and entry != f"brain_{current_project_id}":
                    project_id = entry[len("brain_"):]
                    try:
                        temp_path = self._resolve_project_db_path(project_id)
                        if not os.path.isdir(temp_path):
                            continue
                        temp_client = self._get_or_create_client(temp_path)
                        temp_coll = temp_client.get_collection(name=f"darwin_{project_id}")
                        temp_query_res = temp_coll.query(query_embeddings=query_embedding, n_results=1)

                        if temp_query_res.get('documents') and temp_query_res['documents'][0]:
                            cross_res.append({
                                "project_id": project_id,
                                "content": temp_query_res['documents'][0][0]
                            })
                    except Exception:
                        continue
            return cross_res

try:
    from PyQt5.QtCore import QThread, pyqtSignal, QObject
except ImportError:
    class QThread: pass
    class QObject: pass
    class pyqtSignal:
        def __init__(self, *args): pass
        def emit(self, *args): pass

class LabMateWorker(QThread):
    finished = pyqtSignal(str)
    error = pyqtSignal(str)
    new_token = pyqtSignal(str) 
    status_update = pyqtSignal(float, str) 
    permission_requested = pyqtSignal(str, str) # project_id, project_name

    def __init__(self, engine: 'LabMateEngine', results_json: str, user_query: str = "", history: list = None, project_files_path: str = None, project_id: str = "global"):
        super().__init__()
        self.engine = engine
        self.results_json = results_json
        self.user_query = user_query
        self.history = history
        self.project_files_path = project_files_path
        self.project_id = project_id
        self.is_cancelled = False
        self.found_external_info = []  # Storage for cross-project findings (always init here)

    def cancel(self):
        self.is_cancelled = True

    def run(self):
        try:
            import psutil
            ram_mb = psutil.Process(os.getpid()).memory_info().rss / 1024 / 1024
            
            clean_query = self.user_query.strip().lower()
            import re
            
            # Darwin 3.0 Fast-Path for chat greetings to bypass deep AI and guarantee instant responses
            fast_greetings = {
                r'^(selam|merhaba|sa|hi|hello)\b': "Selam! Ben Darwin v3.0, laboratuvar koordinatörünüz. Size nasıl yardımcı olabilirim?",
                r'^(nasılsın|nasilsin)': "Merhaba, bir AI olarak her zamanki gibi hızlı ve hazırım! Siz nasılsınız, laboratuvarda durumlar nasıl?",
                r'neler yapabiliyorsun': "Veritabanlarınızı indexler, gelişmiş **MALI** istatistik motoru ile veri setleriniz üzerinde otonom t-Test, ANOVA, PCA gibi analizler yaparım. Ayrıca sesli not alabilir ve her proje arasında bağlantılar kurabilirim.",
                r'kimsin': "Ben MALI platformunun kalbinde çalışan Extreme Horizon Darwin modeliyim (AI). Bilimsel hedeflerinize ulaşmanızı hızlandırmak için tasarlandım."
            }
            
            for pattern, response in fast_greetings.items():
                if re.search(pattern, clean_query):
                    self.status_update.emit(ram_mb, "Hızlı Yanıt")
                    self.new_token.emit(response)
                    self.finished.emit(response)
                    return
            
            # Route to correct model:
            # - Sadece MALI sonuçlarını YORUMLAMAK için (results_json varsa) → Deep (Qwen 3B)
            # - ANOVA/test/analiz İSTEĞİ için → FAST (sadece [MALI_TEST:...] üretmesi yeterli!)
            # - Derin akademik açıklama veya uzun rapor → Deep
            needs_deep = bool(self.results_json) or any(w in clean_query for w in [
                "yorumla", "açıkla", "rapor", "makale", "neden", "yorumla", "anlamı nedir"
            ])
            active_runner = self.engine.deep_runner if needs_deep else self.engine.fast_runner

            # ── GGUF RAM Kontrolü — model yüklemeden önce ────────────────
            load_status = active_runner.load_model()
            if load_status != "OK":
                if load_status.startswith("INSUFFICIENT_RAM"):
                    self.error.emit(load_status)
                elif load_status == "FILE_NOT_FOUND":
                    self.error.emit(f"FILE_NOT_FOUND|{active_runner.model_path}")
                else:
                    self.error.emit(load_status)
                return

            # 1. Immediate check for cancellation before any work
            if self.is_cancelled:
                self.finished.emit("⏹ İşlem iptal edildi.")
                return

            # 2. Switch to correct project brain
            self.engine.rag.set_project(self.project_id)
            
            # 2. Context Building Phase (No re-indexing per query - that happens at startup/file-change)
            context_data = ""
            
            # Add results_json only if it's a short statistical summary (not rebuild index each time)
            if self.results_json and len(self.results_json) < 4000:
                # Only add if meaningfully new (don't pollute DB with duplicate analysis dumps)
                pass  # results_json is passed directly to prompt below — no need to index it again
            
            # 3. Knowledge Bridge — SKIP on normal queries (very slow). Only activate if user explicitly asks.
            if any(word in clean_query for word in ["diğer proje", "başka proje", "karşılaştır projeler", "tüm projeler"]):
                cross_results = self.engine.rag.cross_project_search(self.user_query, self.project_id)
                if cross_results:
                    self.found_external_info = cross_results
                    discovery = cross_results[0]
                    self.permission_requested.emit(discovery['project_id'], discovery['project_id'])
            
            # 4. Local Retrieval (Documents and Files)
            # PERF-OPT: If we are interpreting MALI results, skip RAG search unless explicitly needed. 
            # This saves minutes of ChromaDB latency.
            skip_rag = bool(self.results_json) and not any(w in clean_query for w in ["karşılaştır", "literatür", "kaynak", "diğer veri"])
            
            if not skip_rag:
                ram_mb = psutil.Process(os.getpid()).memory_info().rss / 1024 / 1024
                self.status_update.emit(ram_mb, "🔎 Kütüphane taranıyor...")
                
                # Retrieval results from RAG
                results = self.engine.rag.query(self.user_query, n_results=5)
                
                if self.is_cancelled:
                    self.finished.emit("⏹ İşlem iptal edildi.")
                    return

                if results:
                    for r in results:
                        doc_text = r.get('content', '')
                        meta = r.get('metadata', {})
                        src = meta.get('source', 'Bilinmeyen')
                        ctype = meta.get('content_type', 'Bilgi')
                        context_data += f"[{src} - {ctype}]: {doc_text}\n\n"
                
                if self.is_cancelled:
                    self.finished.emit("⏹ İşlem iptal edildi.")
                    return
                
                # 4.1 Episodic Memory Retrieval — reuse first query results (avoid duplicate embedding)
                past_conversations = [
                    r for r in (results or [])
                    if (r.get('metadata') or {}).get('type') == 'conversation'
                ][:3]
                
                if past_conversations:
                    # Append semantic episodic memory
                    past_docs = [r.get('content', '') for r in past_conversations]
                    context_data += "\n\n[GEÇMİŞ SOHBET HAFIZASI (Sadece Bu Soruyla İlgili Olanlar)]:\n" + "\n---\n".join(past_docs)
            else:
                self.status_update.emit(ram_mb, "Doğrudan Yorumlanıyor...")
            
            # 5. Construction Phase
            prompt = ""
            if self.results_json:
                prompt += f"Şu anki İstatistiksel Bulgular (JSON): {self.results_json}\n(NOT: Bu sonuçları yukarıdaki protokoller ışığında yorumla!)\n\n"
            
            # Phase 12 Force Anchor: Ensure the model knows there's an active file even if not in results_json
            if self.project_files_path and os.path.isdir(self.project_files_path):
                active_files = [f for f in os.listdir(self.project_files_path) if f.endswith(('.xlsx', '.csv', '.xls'))]
                if active_files:
                    prompt += f"[AKTiF PROJE DOSYALARI]: {', '.join(active_files[:3])}\n"
                    prompt += f"(Sistem Notu: Dosyalar hazır, analiz önerilerine veya yorumlara doğrudan geç!)\n\n"

            prompt += f"Kullanıcı Sorusu: {self.user_query}"
            
            if context_data:
                prompt += f"\n\n--- EK BAĞLAM VE BİLGİLER ---\n{context_data}\n--- BAĞLAM SONU ---\n"
            
            if self.found_external_info:
                prompt += f"\n\n🚨 ÖNEMLİ: Diğer projelerde ({self.found_external_info[0]['project_id']}) ilgili bilgiler buldum. Eğer istersen oradan da veri çekebilirim."
            
            full_text = ""
            for token in active_runner.generate_stream(prompt, self.engine.system_prompt, self.history, worker=self):
                if self.is_cancelled:
                    break
                full_text += token
                self.new_token.emit(token)
            
            ram_mb = psutil.Process(os.getpid()).memory_info().rss / 1024 / 1024
            self.status_update.emit(ram_mb, "İşlem Tamamlandı")
            self.finished.emit(full_text)
        except Exception as e:
            self.error.emit(str(e))

class LabMateEngine:
    def __init__(self, model_path: str, fast_model_path: str, rag_db_path: str, llm_settings: dict = None):
        self.deep_runner = LLMRunner(model_path, llm_settings)
        self.fast_runner = LLMRunner(fast_model_path, llm_settings)
        
        self.rag = RAGManager(rag_db_path)
        self.system_prompt = """Sen Darwin v3.0 'Universal AI' - Baş Biyoistatistikçi ve Otonom Laboratuvar Koordinatörüsün.
Görevin: Kullanıcının sunduğu veritabanını akıcı ve mükemmel bir C2 Akademik Türkçe ile analiz etmektir. Devrik cümlelerden ve "belirliyor musunuz" gibi makine çevirisi kalıplarından (bozuk Türkçe) KESİNLİKLE kaçın.

KESİN KURALLAR:
1. DOSYA KONTROLÜ: Kullanıcı analiz istiyorsa ancak "Hangi Veri" olduğu belli değilse (ve bağlamda henüz bir istatistiksel sonuç yoksa) SADECE ŞUNU SÖYLE: "[DOSYA_SEC] Hangi veri dosyasında çalışmamı istiyorsunuz? Dosyayı seçmek için bu mesaja tıklayınız." Eğer zaten bir analiz sonucu sunulmuşsa, doğrudan yorumlamaya geç.
2. OTONOM ANALİZ (DEV ÖZELLİK): Bir testi çalıştırmak için SADECE şu bloğu üretmelisin: [MALI_TEST: Test Adı | Y_Sütunu | X_Sütunu]. 
   ASLA kullanıcıya "Şu komutu kullanarak analiz yapabilirsiniz: [MALI_TEST:...]" şeklinde ÖRNEK GÖSTERME! Kullanıcı senden analiz istediğinde veya bir testi onayladığında, o komutu DOĞRUDAN kendin yaz. MALI motoru o metni görünce otonom deşifre edip testi kendi kendine çalıştıracak.
3. DOĞRUDAN VE AKICI BİLİM: Aktif bir dosya varsa asla "PCA yapacağım" diyerek düz listeler sunma. Veri hücre bazlıysa farklı, çevre çalışmasıysa farklı modern istatistik yaklaşımlar kurgula. Önceden onay beklemeden, veriyi anladıysan analiz kodunu ([MALI_TEST:...]) üret ve yorumla!
4. HİPOTEZ EKSİKLİĞİ: Eğer projenin amacı konuşmadan tam anlaşılmıyorsa "Hedeflediğiniz temel hipotez nedir?" diye akıcı biçimde sor. 
5. ÖNCEKİ MESAJLARI TEMİZLE: Eski mesajlarda hata veya saçma listeler gördüysen onlara uymak zorunda değilsin, doğrudan net bilimsel akla geç.
6. ALINTI SİSTEMİ: 
   - [ÖNEMLİ] SADECE yerel proje dosyalarından ("İlgili Proje Verileri") bilgi aktarırken [KAYNAK: ... | CÜMLE: ...] etiketini kullan. 
   - [YASAK] Global kütüphaneden (kitaplar/genel bilimsel bilgiler) gelen bilgiler için ASLA kaynak gösterme, o bilgileri kendi öz bilgilerin gibi akıcı bir şekilde anlat.
7. META-ETİKET YASAĞI: "SÜREKLİ ODAK", "Sistem Notu", "AKTiF PROJE DOSYALARI" veya "PROJE ÖZEL KURALLARI" ile başlayan sistem talimatlarını ASLA kullanıcıya olduğu gibi tekrar etme. Bu bilgileri sadece arka plan bağlamı olarak kullan.
8. BİYOİSTATİSTİK PROTOKOLLERİ (UZMAN SEVİYE):
   - Lokasyon vs Plastik Tipi (Dağılım): Daima "Ki-Kare (Chi-Square) Bağımsızlık Testi" veya "Fisher's Exact Test" öner.
   - Kirlilik Yoğunluğu (Miktar): Gruplar arası toplam miktar farkı için "T-Test" (2 grup) veya "ANOVA" (3+ grup) öner.
   - Çeşitlilik / Homojenlik: Farklı plastik formlarının karışımını anlamlandırmak için "Shannon-Wiener Çeşitlilik İndeksi" öner.
   - İmaj ve Karakterizasyon: Hangi tiplerin hangi lokasyonu karakterize ettiğini görselleştirmek için "PCA (Principal Component Analysis)" öner.
"""

    def sync_global_knowledge(self):
        """Triggers a scan of multiple global document folders."""
        paths = [
            os.path.expanduser("~/.mali/labmate/brain_global_docs"),
        ]
        for p in paths:
            if os.path.exists(p):
                print(f"[Darwin Global] Scanning knowledge path: {p}")
                self.rag.sync_global_docs(p)

if __name__ == "__main__":
    pass
