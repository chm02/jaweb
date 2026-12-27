import { useEffect, useMemo, useRef, useState } from "react";
import QRCode from "qrcode";
import heroArt from "./assets/hero.png";

let sessionStorageWarning = "";

function readSessionValue(key) {
  try {
    return window.sessionStorage.getItem(key) || "";
  } catch (error) {
    sessionStorageWarning = `Le stockage de session est indisponible (${error.message}). Tu peux rejoindre, mais un rechargement effacera ton pseudo et ton jeton joueur.`;
    return "";
  }
}

function writeSessionValue(key, value) {
  try {
    window.sessionStorage.setItem(key, value);
    return true;
  } catch (error) {
    sessionStorageWarning = `Le stockage de session est indisponible (${error.message}). Tu peux jouer, mais un rechargement effacera ton pseudo et ton jeton joueur.`;
    return false;
  }
}

function removeSessionValue(key) {
  try {
    window.sessionStorage.removeItem(key);
  } catch (error) {
    sessionStorageWarning = `Le stockage de session est indisponible (${error.message}).`;
  }
}

const configuredApiUrl = import.meta.env.VITE_API_URL || "";
const API = configuredApiUrl.replace(/\/+$/, "") || window.location.origin;
const PUBLIC_APP_URL = window.location.origin;

function playerJoinUrl(pin) {
  if (!PUBLIC_APP_URL) return "";
  const url = new URL("/play", PUBLIC_APP_URL);
  url.searchParams.set("pin", pin);
  return url.toString();
}
const CATEGORIES = [
  {
    name: "Algorithmique & Structures de données",
    icon: "⌘",
    eyebrow: "PENSER EFFICACEMENT",
    description: "Algorithmes, complexité et structures pour résoudre des problèmes.",
    className: "algorithms",
  },
  {
    name: "Développement Web & API",
    icon: "</>",
    eyebrow: "DU CLIENT AU SERVEUR",
    description: "Web moderne, HTTP, API et bonnes pratiques de développement.",
    className: "web",
  },
  {
    name: "Bases de données & SQL/NoSQL",
    icon: "▤",
    eyebrow: "DONNÉES BIEN STRUCTURÉES",
    description: "Modélisation, requêtes, index et bases documentaires.",
    className: "data",
  },
  {
    name: "Réseaux & Cybersécurité",
    icon: "⌁",
    eyebrow: "CONNECTÉ ET PROTÉGÉ",
    description: "Protocoles réseau et réflexes essentiels de cybersécurité.",
    className: "networks",
  },
  {
    name: "Architecture & DevOps",
    icon: "◇",
    eyebrow: "CONCEVOIR ET LIVRER",
    description: "Architecture logicielle, conteneurs et automatisation.",
    className: "devops",
  },
];
const COURSE_CATEGORIES = CATEGORIES.slice(0, 4);

const createQuestion = () => ({
  prompt: "",
  timeLimitSec: 10,
  basePoints: 1000,
  options: ["", "", "", ""],
  correctOptionIndex: 0,
  type: "SINGLE_CHOICE",
  correctOrder: [0, 1, 2, 3],
});

const createChapter = () => ({
  id: window.crypto?.randomUUID?.() || `chapter-${Date.now()}-${Math.random().toString(36).slice(2)}`,
  title: "",
  description: "",
  pdf: null,
  file: null,
  removePdf: false,
});

function blankQuiz(category = CATEGORIES[0].name) {
  return {
    hostName: "Jaweb",
    title: "",
    category,
    questions: Array.from({ length: 5 }, createQuestion),
  };
}

function canonicalCategory(category) {
  return category;
}

function withFiveQuestions(questions = []) {
  return Array.from({ length: 5 }, (_, index) => {
    const question = questions[index];
    return question
      ? {
        ...createQuestion(),
        ...question,
        options: Array.from({ length: 4 }, (_, optionIndex) => question.options?.[optionIndex] || ""),
        correctOrder: Array.from({ length: 4 }, (_, orderIndex) => (
          question.correctOrder?.[orderIndex] ?? orderIndex
        )),
        type: question.type || "SINGLE_CHOICE",
        timeLimitSec: 10,
      }
      : createQuestion();
  });
}

function formatTime(milliseconds) {
  return `${Math.max(0, milliseconds / 1000).toFixed(1)} s`;
}

async function request(path, { method = "GET", body, token } = {}) {
  if (!API) {
    throw new Error(`VITE_API_URL n’est pas configurée ; requête non envoyée : ${path} depuis ${window.location.origin}.`);
  }
  const requestUrl = `${API}${path}`;
  const isFormData = body instanceof FormData;
  let response;
  try {
    response = await fetch(requestUrl, {
      method,
      headers: {
        ...(body === undefined || isFormData ? {} : { "Content-Type": "application/json" }),
        ...(token ? { Authorization: `Bearer ${token}` } : {}),
      },
      ...(body === undefined ? {} : { body: isFormData ? body : JSON.stringify(body) }),
    });
  } catch {
    throw new Error(`Erreur réseau/CORS : impossible de joindre ${requestUrl} depuis ${window.location.origin} (aucun statut HTTP reçu). Vérifie que le backend écoute sur le port 8080 et autorise cette origine.`);
  }

  if (!response.ok) {
    const statusMessages = {
      401: "Authentification refusée. Vérifie le mot de passe ou reconnecte-toi.",
      403: "Accès refusé. Vérifie les autorisations et la configuration CORS.",
      404: "Quiz ou session introuvable.",
      409: "Cette action n’est pas disponible dans l’état actuel de la partie.",
    };
    let message = statusMessages[response.status]
      || (response.status >= 500
        ? `Erreur serveur (${response.status}). Vérifie que MongoDB est accessible.`
        : `Erreur HTTP ${response.status}.`);
    try {
      const error = await response.json();
      message = error.message || error.detail || message;
    } catch {
      // Keep the status-specific message when the server has no JSON response.
    }
    const requestError = new Error(`HTTP ${response.status} sur ${requestUrl} : ${message}`);
    requestError.status = response.status;
    throw requestError;
  }
  return response.status === 204 ? null : response.json();
}

function App() {
  const initialPin = new URLSearchParams(window.location.search).get("pin") || "";
  const [quizzes, setQuizzes] = useState([]);
  const [loadingQuizzes, setLoadingQuizzes] = useState(true);
  const [homeError, setHomeError] = useState("");
  const [courseError, setCourseError] = useState("");
  const [categoryModal, setCategoryModal] = useState("");
  const [adminView, setAdminView] = useState(window.location.pathname === "/admin");
  const [pageView, setPageView] = useState(window.location.pathname === "/courses" ? "courses" : "quiz");
  const [adminSection, setAdminSection] = useState("quiz");
  const [adminKey, setAdminKey] = useState("");
  const [adminToken, setAdminToken] = useState(
    () => readSessionValue("jaweb-admin-token")
  );
  const [adminError, setAdminError] = useState("");
  const [adminBusy, setAdminBusy] = useState(false);
  const [adminQuizzes, setAdminQuizzes] = useState([]);
  const [courses, setCourses] = useState([]);
  const [adminCourses, setAdminCourses] = useState([]);
  const [loadingCourses, setLoadingCourses] = useState(true);
  const [adminCoursesLoading, setAdminCoursesLoading] = useState(false);
  const [editor, setEditor] = useState(null);
  const [courseEditor, setCourseEditor] = useState(null);
  const [courseDraft, setCourseDraft] = useState({
    title: "",
    category: COURSE_CATEGORIES[0].name,
    description: "",
    chapters: [createChapter()],
  });
  const [quizDraft, setQuizDraft] = useState(blankQuiz());
  const [adminLoading, setAdminLoading] = useState(false);
  const [saving, setSaving] = useState(false);
  const [sessionPin, setSessionPin] = useState(initialPin);
  const [gameMode, setGameMode] = useState(initialPin ? "player" : "");
  const [activePin, setActivePin] = useState(() => (
    initialPin && readSessionValue(`jaweb-player-token-${initialPin}`)
      ? initialPin
      : ""
  ));
  const [session, setSession] = useState(null);
  const [playerName, setPlayerName] = useState(() => (
    initialPin ? readSessionValue(`jaweb-player-${initialPin}`) : ""
  ));
  const [playerToken, setPlayerToken] = useState(() => (
    initialPin ? readSessionValue(`jaweb-player-token-${initialPin}`) : ""
  ));
  const [joined, setJoined] = useState(() => Boolean(
    initialPin && readSessionValue(`jaweb-player-token-${initialPin}`)
  ));
  const [gameError, setGameError] = useState(() => sessionStorageWarning);
  const [gameBusy, setGameBusy] = useState(false);
  const [linkCopied, setLinkCopied] = useState(false);
  const [remainingMs, setRemainingMs] = useState(0);
  const [orderSelection, setOrderSelection] = useState([]);
  const [audioEnabled, setAudioEnabled] = useState(false);
  const [audioMessage, setAudioMessage] = useState("");
  const [audioStatus, setAudioStatus] = useState("muted");
  const qrRef = useRef(null);
  const audioContextRef = useRef(null);
  const remainingMsRef = useRef(remainingMs);

  const selectedCategory = CATEGORIES.find((item) => item.name === categoryModal);
  const categoryQuizzes = quizzes.filter((quiz) => canonicalCategory(quiz.category) === categoryModal);
  const sortedPlayers = useMemo(
    () => (Array.isArray(session?.players) ? session.players : [])
      .filter((player) => player && typeof player === "object")
      .sort((first, second) => (Number(second.score) || 0) - (Number(first.score) || 0)),
    [session?.players]
  );
  const currentPlayer = (Array.isArray(session?.players) ? session.players : []).find(
    (player) => typeof player?.nickname === "string"
      && player.nickname.toLowerCase() === playerName.trim().toLowerCase()
  );

  async function loadQuizzes() {
    setLoadingQuizzes(true);
    setHomeError("");
    try {
      const response = await request("/api/quizzes");
      setQuizzes(Array.isArray(response) ? response : []);
    } catch (loadError) {
      setHomeError(loadError.message);
    } finally {
      setLoadingQuizzes(false);
    }
  }

  async function loadCourses() {
    setLoadingCourses(true);
    setCourseError("");
    try {
      const response = await request("/api/courses");
      setCourses(Array.isArray(response) ? response : []);
    } catch (loadError) {
      setCourseError(loadError.message);
    } finally {
      setLoadingCourses(false);
    }
  }

  async function loadAdminQuizzes(token = adminToken) {
    if (!token) return;
    setAdminLoading(true);
    setAdminError("");
    try {
      const response = await request("/api/admin/quizzes", { token });
      setAdminQuizzes(Array.isArray(response) ? response : []);
    } catch (loadError) {
      setAdminError(loadError.message);
      if (loadError.status === 401 || loadError.status === 403) {
        removeSessionValue("jaweb-admin-token");
        setAdminToken("");
      }
    } finally {
      setAdminLoading(false);
    }
  }

  async function loadAdminCourses(token = adminToken) {
    if (!token) return;
    setAdminCoursesLoading(true);
    setAdminError("");
    try {
      const response = await request("/api/admin/courses", { token });
      setAdminCourses(Array.isArray(response) ? response : []);
    } catch (loadError) {
      setAdminError(loadError.message);
      if (loadError.status === 401 || loadError.status === 403) {
        removeSessionValue("jaweb-admin-token");
        setAdminToken("");
      }
    } finally {
      setAdminCoursesLoading(false);
    }
  }

  useEffect(() => {
    loadQuizzes();
    loadCourses();
  }, []);

  useEffect(() => {
    if (initialPin && sessionStorageWarning) setGameError(sessionStorageWarning);
  }, [initialPin]);

  useEffect(() => {
    if (initialPin && homeError) setGameError(homeError);
  }, [initialPin, homeError]);

  useEffect(() => {
    if (adminView && adminToken) {
      loadAdminQuizzes();
      loadAdminCourses();
    }
  }, [adminView, adminToken]);

  useEffect(() => {
    const onPopState = () => {
      setAdminView(window.location.pathname === "/admin");
      setPageView(window.location.pathname === "/courses" ? "courses" : "quiz");
      const pin = new URLSearchParams(window.location.search).get("pin") || "";
      setSessionPin(pin);
      setGameMode(pin ? "player" : "");
      if (!pin) {
        setActivePin("");
        setSession(null);
        setJoined(false);
      }
    };
    window.addEventListener("popstate", onPopState);
    return () => window.removeEventListener("popstate", onPopState);
  }, []);

  useEffect(() => {
    setOrderSelection([]);
  }, [session?.questionIndex, session?.questionType, sessionPin]);

  useEffect(() => {
    if (!sessionPin || gameMode !== "host" || !qrRef.current) return;
    const joinUrl = playerJoinUrl(sessionPin);
    if (!joinUrl) {
      setGameError("Le QR code ne peut pas utiliser localhost. Ouvre Jaweb avec l’adresse LAN du PC pour inviter les téléphones.");
      return;
    }
    QRCode.toCanvas(qrRef.current, joinUrl, {
      width: 220,
      margin: 1,
      errorCorrectionLevel: "M",
    }).catch((qrError) => setGameError(`Impossible de générer le QR code : ${qrError.message}`));
  }, [sessionPin, gameMode]);

  useEffect(() => {
    if (!activePin) return undefined;
    if (!API) {
      setGameError(`VITE_API_URL n’est pas configurée ; synchronisation non envoyée : ${window.location.origin}/api/sessions/${encodeURIComponent(activePin)}.`);
      return undefined;
    }
    let source;
    let pollInterval;
    let cancelled = false;
    let pollInFlight = false;

    const pollSession = async () => {
      if (cancelled || pollInFlight) return;
      pollInFlight = true;
      try {
        const latest = await request(`/api/sessions/${encodeURIComponent(activePin)}`);
        if (!cancelled) {
          setSession(latest);
          setGameError("");
        }
      } catch (syncError) {
        if (!cancelled) setGameError(syncError.message);
      } finally {
        pollInFlight = false;
      }
    };
    const startPolling = () => {
      if (pollInterval) return;
      pollSession();
      pollInterval = window.setInterval(pollSession, 2000);
    };
    const stopPolling = () => {
      if (!pollInterval) return;
      window.clearInterval(pollInterval);
      pollInterval = undefined;
    };

    startPolling();
    if (typeof EventSource === "undefined") {
      return () => {
        cancelled = true;
        stopPolling();
      };
    } else {
      const eventsUrl = `${API}/api/sessions/${encodeURIComponent(activePin)}/events`;
      source = new EventSource(eventsUrl);
      source.addEventListener("session", (event) => {
        try {
          setSession(JSON.parse(event.data));
          setGameError("");
        } catch {
          setGameError("La mise à jour de la partie est illisible.");
          startPolling();
        }
      });
      source.onopen = () => {
        setGameError("");
      };
      source.onerror = () => {
        setGameError(`Flux temps réel indisponible (${eventsUrl}; aucun statut HTTP fourni par le navigateur). Synchronisation de secours par polling activée.`);
        startPolling();
      };
    }

    return () => {
      cancelled = true;
      stopPolling();
      source?.close();
    };
  }, [activePin]);

  useEffect(() => {
    remainingMsRef.current = remainingMs;
  }, [remainingMs]);

  useEffect(() => {
    const context = audioContextRef.current;
    if (!audioEnabled || session?.status !== "QUESTION_ACTIVE" || context?.state !== "running") {
      return undefined;
    }

    let cancelled = false;
    let pulseTimeout;
    const pulse = () => {
      if (cancelled || context.state !== "running") return;
      const remaining = remainingMsRef.current;
      if (remaining <= 0) return;
      const urgent = remaining <= 3000;
      try {
        playAudioTone(context, urgent ? 440 : 220, urgent ? 0.1 : 0.065, urgent ? 0.11 : 0.16);
        pulseTimeout = window.setTimeout(pulse, urgent ? 250 : 800);
      } catch (error) {
        setAudioEnabled(false);
        setAudioStatus("blocked");
        setAudioMessage(`Ambiance sonore désactivée : ${error.message}`);
      }
    };
    pulse();

    return () => {
      cancelled = true;
      if (pulseTimeout) window.clearTimeout(pulseTimeout);
    };
  }, [audioEnabled, audioStatus, session?.questionEndsAt, session?.status]);

  useEffect(() => {
    if (session?.status !== "QUESTION_ACTIVE") {
      setAudioEnabled(false);
      setAudioStatus("muted");
    }
  }, [session?.status]);

  useEffect(() => () => {
    const context = audioContextRef.current;
    if (context && context.state !== "closed") {
      context.close().catch((error) => console.warn("Fermeture du contexte audio impossible.", error));
    }
    audioContextRef.current = null;
  }, []);

  useEffect(() => {
    if (!session?.questionEndsAt || session.status !== "QUESTION_ACTIVE") {
      setRemainingMs(0);
      return undefined;
    }
    const updateTimer = () => setRemainingMs(
      Math.max(0, Date.parse(session.questionEndsAt) - Date.now())
    );
    updateTimer();
    const timer = window.setInterval(updateTimer, 100);
    return () => window.clearInterval(timer);
  }, [session?.questionEndsAt, session?.status]);

  useEffect(() => {
    if (!categoryModal && !sessionPin && !editor && !courseEditor) return undefined;
    const onKeyDown = (event) => {
      if (event.key === "Escape") {
        if (editor) setEditor(null);
        else if (courseEditor) setCourseEditor(null);
        else if (sessionPin) closeGame();
        else setCategoryModal("");
      }
    };
    window.addEventListener("keydown", onKeyDown);
    return () => window.removeEventListener("keydown", onKeyDown);
  }, [categoryModal, sessionPin, editor, courseEditor]);

  function navigateAdmin() {
    window.history.pushState({}, "", "/admin");
    setCategoryModal("");
    setAdminView(true);
    setAdminError("");
  }

  function navigateHome() {
    window.history.pushState({}, "", "/");
    setAdminView(false);
    setPageView("quiz");
    setEditor(null);
    setCourseEditor(null);
  }

  function navigateCourses() {
    window.history.pushState({}, "", "/courses");
    setAdminView(false);
    setPageView("courses");
    setCategoryModal("");
    setEditor(null);
    setCourseEditor(null);
  }

  async function adminLogin(event) {
    event.preventDefault();
    setAdminError("");
    setAdminBusy(true);
    try {
      const result = await request("/api/admin/auth", {
        method: "POST",
        body: { key: adminKey },
      });
      if (!result?.token) throw new Error("Le serveur n’a pas renvoyé de jeton administrateur.");
      writeSessionValue("jaweb-admin-token", result.token);
      setAdminToken(result.token);
      setAdminKey("");
      window.history.pushState({}, "", "/admin");
      setAdminView(true);
    } catch (loginError) {
      setAdminError(loginError.message);
    } finally {
      setAdminBusy(false);
    }
  }

  function adminLogout(errorMessage = "") {
    removeSessionValue("jaweb-admin-token");
    setAdminToken("");
    setAdminQuizzes([]);
    setAdminCourses([]);
    setAdminView(false);
    setAdminError(errorMessage);
    window.history.pushState({}, "", "/");
    setPageView("quiz");
  }

  function openEditor(quiz = null) {
    setAdminError("");
    if (!quiz) {
      setQuizDraft(blankQuiz());
      setEditor({ id: null });
      return;
    }
    setQuizDraft({
      hostName: quiz.hostName || "Jaweb",
      title: quiz.title || "",
      category: CATEGORIES.some((item) => item.name === canonicalCategory(quiz.category))
        ? canonicalCategory(quiz.category)
        : CATEGORIES[0].name,
      questions: withFiveQuestions(quiz.questions),
      pinCode: quiz.pinCode,
      createdAt: quiz.createdAt,
    });
    setEditor({ id: quiz.id });
  }

  function updateQuestion(questionIndex, field, value) {
    setQuizDraft((current) => ({
      ...current,
      questions: current.questions.map((question, index) => (
        index === questionIndex ? { ...question, [field]: value } : question
      )),
    }));
  }

  function updateOption(questionIndex, optionIndex, value) {
    setQuizDraft((current) => ({
      ...current,
      questions: current.questions.map((question, index) => (
        index === questionIndex
          ? {
            ...question,
            options: question.options.map((option, answerIndex) => (
              answerIndex === optionIndex ? value : option
            )),
          }
          : question
      )),
    }));
  }

  function updateCorrectOrder(questionIndex, orderIndex, optionIndex) {
    setQuizDraft((current) => ({
      ...current,
      questions: current.questions.map((question, index) => {
        if (index !== questionIndex) return question;
        const correctOrder = [...question.correctOrder];
        const previousIndex = correctOrder[orderIndex];
        const duplicatePosition = correctOrder.indexOf(optionIndex);
        correctOrder[orderIndex] = optionIndex;
        if (duplicatePosition >= 0 && duplicatePosition !== orderIndex) {
          correctOrder[duplicatePosition] = previousIndex;
        }
        return { ...question, correctOrder };
      }),
    }));
  }

  function openCourseEditor(course = null) {
    setAdminError("");
    setCourseDraft(course ? {
      ...course,
      chapters: (course.chapters || []).map((chapter) => ({
        ...chapter,
        file: null,
        removePdf: false,
      })),
    } : {
      title: "",
      category: COURSE_CATEGORIES[0].name,
      description: "",
      chapters: [createChapter()],
    });
    setCourseEditor({ id: course?.id || null });
  }

  function updateChapter(index, field, value) {
    setCourseDraft((current) => ({
      ...current,
      chapters: current.chapters.map((chapter, chapterIndex) => (
        chapterIndex === index ? { ...chapter, [field]: value } : chapter
      )),
    }));
  }

  async function saveQuiz(event) {
    event.preventDefault();
    const incomplete = quizDraft.questions.findIndex((question) => (
      !question.prompt.trim() || question.options.some((option) => !option.trim())
    ));
    if (incomplete >= 0) {
      setAdminError(`Complète l’énoncé et les quatre réponses de la question ${incomplete + 1}.`);
      return;
    }
    setSaving(true);
    setAdminError("");
    try {
      const id = editor.id;
      await request(id ? `/api/quizzes/${encodeURIComponent(id)}` : "/api/quizzes", {
        method: id ? "PUT" : "POST",
        token: adminToken,
        body: {
          ...quizDraft,
          questions: quizDraft.questions.map((question) => ({
            ...question,
            timeLimitSec: 10,
            options: question.options.map((option) => option.trim()),
            correctOrder: question.correctOrder.map(Number),
          })),
        },
      });
      setEditor(null);
      await Promise.all([loadAdminQuizzes(), loadQuizzes()]);
    } catch (saveError) {
      setAdminError(saveError.message);
      if (saveError.status === 401 || saveError.status === 403) adminLogout(saveError.message);
    } finally {
      setSaving(false);
    }
  }

  async function deleteQuiz(quiz) {
    if (!window.confirm(`Supprimer « ${quiz.title} » ? Cette action est définitive.`)) return;
    setAdminError("");
    try {
      await request(`/api/quizzes/${encodeURIComponent(quiz.id)}`, {
        method: "DELETE",
        token: adminToken,
      });
      await Promise.all([loadAdminQuizzes(), loadQuizzes()]);
    } catch (deleteError) {
      setAdminError(deleteError.message);
      if (deleteError.status === 401 || deleteError.status === 403) adminLogout(deleteError.message);
    }
  }

  async function saveCourse(event) {
    event.preventDefault();
    if (!courseDraft.title.trim() || !courseDraft.chapters.length
        || courseDraft.chapters.some((chapter) => !chapter.title.trim())) {
      setAdminError("Chaque cours doit avoir un titre et au moins un chapitre nommé.");
      return;
    }
    setSaving(true);
    setAdminError("");
    try {
      const id = courseEditor.id;
      const savedCourse = await request(id ? `/api/courses/${encodeURIComponent(id)}` : "/api/courses", {
        method: id ? "PUT" : "POST",
        token: adminToken,
        body: {
          title: courseDraft.title.trim(),
          category: courseDraft.category,
          description: courseDraft.description,
          chapters: courseDraft.chapters.map(({ id: chapterId, title, description }) => ({
            id: chapterId,
            title: title.trim(),
            description,
          })),
        },
      });
      setCourseEditor({ id: savedCourse.id });
      for (const chapter of courseDraft.chapters) {
        const chapterPath = `/api/courses/${encodeURIComponent(savedCourse.id)}/chapters/${encodeURIComponent(chapter.id)}/pdf`;
        if (chapter.file) {
          const data = new FormData();
          data.append("file", chapter.file);
          await request(chapterPath, { method: "PUT", token: adminToken, body: data });
        } else if (chapter.removePdf) {
          await request(chapterPath, { method: "DELETE", token: adminToken });
        }
      }
      setCourseEditor(null);
      await Promise.all([loadAdminCourses(), loadCourses()]);
    } catch (saveError) {
      setAdminError(saveError.message);
      if (saveError.status === 401 || saveError.status === 403) adminLogout(saveError.message);
    } finally {
      setSaving(false);
    }
  }

  async function deleteCourse(course) {
    if (!window.confirm(`Supprimer « ${course.title} » et tous ses supports PDF ? Cette action est définitive.`)) return;
    setAdminError("");
    try {
      await request(`/api/courses/${encodeURIComponent(course.id)}`, {
        method: "DELETE",
        token: adminToken,
      });
      await Promise.all([loadAdminCourses(), loadCourses()]);
    } catch (deleteError) {
      setAdminError(deleteError.message);
      if (deleteError.status === 401 || deleteError.status === 403) adminLogout(deleteError.message);
    }
  }

  async function openGame(quiz) {
    setCategoryModal("");
    setGameError("");
    setGameBusy(true);
    setSessionPin(quiz.pinCode);
    setGameMode("host");
    setSession(null);
    setJoined(false);
    setPlayerName("");
    setPlayerToken("");
    setActivePin("");
    window.history.pushState({}, "", `/play?pin=${encodeURIComponent(quiz.pinCode)}`);
    try {
      const lobby = await request(
        `/api/sessions/${encodeURIComponent(quiz.pinCode)}/open`,
        { method: "POST" }
      );
      setSession(lobby);
      setActivePin(lobby.pinCode);
    } catch (openError) {
      if (openError.status === 409) {
        try {
          const currentSession = await request(`/api/sessions/${encodeURIComponent(quiz.pinCode)}`);
          setSession(currentSession);
          setActivePin(currentSession.pinCode);
        } catch (sessionError) {
          setGameError(sessionError.message);
        }
      } else {
        setGameError(openError.message);
      }
    } finally {
      setGameBusy(false);
    }
  }

  async function joinGame(event) {
    event.preventDefault();
    setGameError("");
    setGameBusy(true);
    try {
      const joinedSession = await request(
        `/api/sessions/${encodeURIComponent(sessionPin)}/join`,
        {
          method: "POST",
          body: { nickname: playerName.trim(), playerToken },
        }
      );
      setSession(joinedSession.session);
      setJoined(true);
      setActivePin(joinedSession.session.pinCode);
      setPlayerToken(joinedSession.playerToken);
      writeSessionValue(`jaweb-player-${sessionPin}`, playerName.trim());
      writeSessionValue(`jaweb-player-token-${sessionPin}`, joinedSession.playerToken);
      if (sessionStorageWarning) setGameError(sessionStorageWarning);
    } catch (joinError) {
      setGameError(joinError.message);
    } finally {
      setGameBusy(false);
    }
  }

  async function startGame() {
    setGameError("");
    setGameBusy(true);
    try {
      const started = await request(
        `/api/sessions/${encodeURIComponent(sessionPin)}/start`,
        { method: "POST" }
      );
      setSession(started);
      setActivePin(started.pinCode);
    } catch (startError) {
      setGameError(startError.message);
    } finally {
      setGameBusy(false);
    }
  }

  async function submitAnswer(optionIndex, orderedOptionIndexes) {
    if (!session || !playerName || !joined || currentPlayer?.answeredCurrentQuestion) return;
    setGameError("");
    try {
      const updated = await request(
        `/api/sessions/${encodeURIComponent(sessionPin)}/answers`,
        {
          method: "POST",
          body: {
            nickname: playerName,
            playerToken,
            ...(orderedOptionIndexes ? { orderedOptionIndexes } : { optionIndex }),
          },
        }
      );
      setSession(updated);
    } catch (answerError) {
      setGameError(answerError.message);
    }
  }

  function selectOrderOption(optionIndex) {
    if (orderSelection.includes(optionIndex) || currentPlayer?.answeredCurrentQuestion) return;
    setOrderSelection((current) => [...current, optionIndex]);
  }

  function submitOrderAnswer() {
    if (orderSelection.length !== session?.options?.length) {
      setGameError("Place chaque élément avant de valider l’ordre.");
      return;
    }
    submitAnswer(null, orderSelection);
  }

  function getAudioContext() {
    const AudioContextConstructor = window.AudioContext || window.webkitAudioContext;
    if (typeof AudioContextConstructor !== "function") {
      throw new Error("Audio Web indisponible sur ce navigateur.");
    }

    if (!audioContextRef.current || audioContextRef.current.state === "closed") {
      const context = new AudioContextConstructor();
      setAudioStatus(context.state);
      context.onstatechange = () => {
        setAudioStatus(context.state === "running" ? "active" : context.state);
      };
      audioContextRef.current = context;
    }
    return audioContextRef.current;
  }

  function playAudioTone(context, frequency, volume, duration) {
    const oscillator = context.createOscillator();
    const gain = context.createGain();
    const startAt = context.currentTime;
    oscillator.type = "sine";
    oscillator.frequency.setValueAtTime(frequency, startAt);
    gain.gain.setValueAtTime(0.0001, startAt);
    gain.gain.exponentialRampToValueAtTime(volume, startAt + 0.015);
    gain.gain.exponentialRampToValueAtTime(0.0001, startAt + duration);
    oscillator.connect(gain);
    gain.connect(context.destination);
    oscillator.onended = () => {
      oscillator.disconnect();
      gain.disconnect();
    };
    oscillator.start(startAt);
    oscillator.stop(startAt + duration + 0.02);
  }

  function activateAudio(enableTimer) {
    try {
      const context = getAudioContext();
      const resume = context.state !== "running" ? context.resume() : Promise.resolve();
      playAudioTone(context, enableTimer ? 660 : 880, 0.12, enableTimer ? 0.12 : 0.2);
      resume.then(() => {
        if (context.state !== "running") {
          throw new Error("Le navigateur n’a pas démarré le moteur audio.");
        }
        setAudioStatus("active");
        setAudioMessage("");
        if (enableTimer) setAudioEnabled(true);
      }).catch((error) => {
        setAudioStatus("blocked");
        setAudioMessage(`Audio bloqué par le navigateur : ${error.message}. Touchez « Tester le son » pour réessayer.`);
      });
    } catch (error) {
      setAudioStatus("blocked");
      setAudioMessage(`${error.message} Le quiz continue en silence.`);
    }
  }

  function toggleQuestionAudio() {
    if (audioEnabled) {
      setAudioEnabled(false);
      setAudioStatus("muted");
      setAudioMessage("");
      return;
    }
    activateAudio(true);
  }

  function testQuestionAudio() {
    activateAudio(audioEnabled);
  }

  function choosePin(event) {
    event.preventDefault();
    const data = new FormData(event.currentTarget);
    const pin = String(data.get("pin") || "").trim();
    if (!/^\d{6}$/.test(pin)) {
      setHomeError("Saisis un code PIN composé de 6 chiffres.");
      return;
    }
    setSessionPin(pin);
    setGameMode("player");
    setSession(null);
    setJoined(false);
    setPlayerName("");
    setPlayerToken("");
    setActivePin("");
    setGameError("");
    window.history.pushState({}, "", `/play?pin=${encodeURIComponent(pin)}`);
  }

  function closeGame() {
    setSessionPin("");
    setGameMode("");
    setSession(null);
    setActivePin("");
    setJoined(false);
    setGameError("");
    window.history.pushState({}, "", adminView ? "/admin" : pageView === "courses" ? "/courses" : "/");
  }

  async function copyJoinLink() {
    const joinUrl = playerJoinUrl(sessionPin);
    try {
      if (navigator.clipboard?.writeText) {
        await navigator.clipboard.writeText(joinUrl);
      } else {
        const input = document.createElement("textarea");
        input.value = joinUrl;
        input.setAttribute("readonly", "");
        input.style.position = "fixed";
        input.style.opacity = "0";
        document.body.appendChild(input);
        input.select();
        const copied = document.execCommand("copy");
        input.remove();
        if (!copied) throw new Error("Copie non autorisée par le navigateur.");
      }
      setLinkCopied(true);
      window.setTimeout(() => setLinkCopied(false), 2000);
    } catch (copyError) {
      setGameError(`Copie du lien impossible : ${copyError.message} Sélectionne le lien ou saisis le PIN.`);
    }
  }

  function renderHeader() {
    return (
      <header className="jw-header">
        <button className="jw-brand" type="button" onClick={navigateHome} aria-label="Jaweb, accueil">
          <span className="jw-brand-icon">J</span>
          <span>jaweb<span className="jw-brand-dot">.</span></span>
        </button>
        <div className="jw-header-right">
          <nav className="jw-main-nav" aria-label="Navigation principale">
            <button
              className={`jw-nav-button${pageView === "quiz" && !adminView ? " is-current" : ""}`}
              type="button"
              onClick={navigateHome}
            >
              Quiz
            </button>
            <button
              className={`jw-nav-button${pageView === "courses" && !adminView ? " is-current" : ""}`}
              type="button"
              onClick={navigateCourses}
            >
              Cours
            </button>
          </nav>
          {adminToken ? (
            <>
              <button
                className={`jw-admin-link${adminView ? " is-current" : ""}`}
                type="button"
                onClick={navigateAdmin}
              >
                <span aria-hidden="true">◈</span> Administration
              </button>
              <button className="jw-login-submit jw-logout" type="button" onClick={adminLogout}>
                Quitter
              </button>
            </>
          ) : (
            <form className="jw-admin-login" onSubmit={adminLogin}>
              <label className="visually-hidden" htmlFor="admin-password">Mot de passe admin</label>
              <input
                id="admin-password"
                type="password"
                placeholder="Admin"
                autoComplete="current-password"
                aria-label="Mot de passe administrateur"
                required
                value={adminKey}
                onChange={(event) => {
                  setAdminKey(event.target.value);
                  setAdminError("");
                }}
              />
              <button className="jw-login-submit" type="submit" disabled={adminBusy}>
                {adminBusy ? "…" : "Entrer"}
              </button>
              {adminError && !adminView && <span className="jw-login-error" role="alert">{adminError}</span>}
            </form>
          )}
        </div>
      </header>
    );
  }

  function renderLeaderboard(isFinal = false) {
    return (
      <ol className="jw-leaderboard">
        {sortedPlayers.map((player, index) => (
          <li
            className={`${index === 0 && isFinal ? "is-winner " : ""}${player.nickname === playerName ? "is-you" : ""}`}
            key={`${player.nickname || "joueur"}-${index}`}
          >
            <span className="jw-rank">{["🥇", "🥈", "🥉"][index] || String(index + 1).padStart(2, "0")}</span>
            <span className="jw-player-name">{player.nickname || "Joueur"}{player.nickname === playerName ? " (toi)" : ""}</span>
            <strong>{(Number(player.score) || 0).toLocaleString("fr-FR")} pts</strong>
            {!isFinal && (
              <span className="jw-answer-state">
                {player.answeredCurrentQuestion ? "Réponse reçue" : "En attente"}
              </span>
            )}
          </li>
        ))}
        {sortedPlayers.length === 0 && <li className="jw-empty-rank">Les joueurs arrivent…</li>}
      </ol>
    );
  }

  function renderPlayerHistory(player) {
    const history = Array.isArray(player?.answerHistory)
      ? player.answerHistory.filter((entry) => entry && typeof entry === "object")
      : [];
    return (
      <section className="jw-player-history" aria-label={`Historique des réponses de ${player?.nickname || "ce joueur"}`}>
        <h4>{player?.nickname === playerName ? "Mon historique de réponses" : `Réponses de ${player?.nickname || "ce joueur"}`}</h4>
        {history.length ? (
          <ol>
            {history.map((entry) => {
              const response = Array.isArray(entry.response) ? entry.response : [];
              const expected = Array.isArray(entry.expectedResponse) ? entry.expectedResponse : [];
              const separator = entry.type === "ORDER" ? " → " : " · ";
              return (
                <li className={`jw-history-entry${entry.correct ? " is-correct" : " is-incorrect"}`} key={entry.questionIndex}>
                  <div className="jw-history-entry-heading">
                    <strong>Question {Number(entry.questionIndex || 0) + 1}</strong>
                    <span>{entry.correct ? `+${entry.pointsEarned || 0} pts` : "Incorrect · 0 pt"}</span>
                  </div>
                  <p>{entry.question || "Question indisponible"}</p>
                  <span className="jw-history-answer"><b>Ta réponse :</b> {response.length ? response.join(separator) : "Aucune réponse"}</span>
                  <span className="jw-history-answer"><b>Réponse attendue :</b> {expected.length ? expected.join(separator) : "Non disponible"}</span>
                </li>
              );
            })}
          </ol>
        ) : (
          <p className="jw-history-empty">Aucun détail de réponse n’a été conservé pour cette partie.</p>
        )}
      </section>
    );
  }

  function renderQuestion() {
    const questionLive = session?.status === "QUESTION_ACTIVE";
    const isOrderQuestion = session?.questionType === "ORDER";
    const alreadyAnswered = Boolean(currentPlayer?.answeredCurrentQuestion);
    return (
      <section className="jw-round">
        <div className="jw-round-top">
          <span>QUESTION {(session?.questionIndex ?? 0) + 1} / {session?.questionCount || 5}</span>
          <strong className={remainingMs <= 2000 ? "jw-clock is-urgent" : "jw-clock"}>
            {formatTime(remainingMs)}
          </strong>
        </div>
        <div className="jw-progress"><span style={{ width: `${Math.min(100, remainingMs / 100)}%` }} /></div>
        <div className="jw-question-toolbar">
          <span className={`jw-question-type jw-question-type-${session?.questionType || "SINGLE_CHOICE"}`}>
            {isOrderQuestion ? "CLASSEMENT · TOUCHE LES ÉLÉMENTS DANS L’ORDRE" : session?.questionType === "TRAP" ? "QUESTION PIÈGE · TROUVE L’INTRUS" : "CHOIX UNIQUE"}
          </span>
          <button
            className={`jw-audio-toggle${audioStatus === "active" && audioEnabled ? " is-enabled" : ""}`}
            type="button"
            onClick={toggleQuestionAudio}
            aria-pressed={audioEnabled}
          >
            {audioEnabled ? "♫ Mute" : "♫ Play"}
          </button>
          <button className="jw-audio-toggle jw-audio-test" type="button" onClick={testQuestionAudio}>
            Tester le son
          </button>
          <span className={`jw-audio-status${audioEnabled && audioStatus === "active" ? " is-active" : ""}`} role="status">
            {audioEnabled && audioStatus === "active" ? "● Son actif" : audioEnabled ? "◌ Lecture bloquée" : "○ Muet"}
          </span>
        </div>
        {audioMessage && <p className="jw-audio-message" role="status">{audioMessage}</p>}
        <div className={`jw-question-illustration jw-illustration-${session?.questionType || "SINGLE_CHOICE"}`} aria-hidden="true">
          <img src={heroArt} alt="" onError={(event) => { event.currentTarget.hidden = true; }} />
          <span>{isOrderQuestion ? "↗" : session?.questionType === "TRAP" ? "!" : "?"}</span>
        </div>
        <h3>{session?.currentPrompt || "La question arrive…"}</h3>
        <div className="jw-answers">
          {(session?.options || []).map((option, index) => (
            <button
              className={`jw-answer jw-answer-${index % 4}${orderSelection.includes(index) ? " is-ordered" : ""}`}
              disabled={gameMode !== "player" || !joined || !questionLive || alreadyAnswered || remainingMs <= 0 || (isOrderQuestion && orderSelection.includes(index))}
              key={`${session?.questionIndex}-${index}`}
              onClick={() => (isOrderQuestion ? selectOrderOption(index) : submitAnswer(index))}
              type="button"
            >
              <span>{isOrderQuestion && orderSelection.includes(index)
                ? orderSelection.indexOf(index) + 1
                : ["▲", "◆", "●", "■"][index % 4]}</span>{option}
            </button>
          ))}
        </div>
        {isOrderQuestion && gameMode === "player" && joined && questionLive && !alreadyAnswered && (
          <div className="jw-order-actions">
            <span>{orderSelection.length} / {session.options.length} éléments placés</span>
            <button type="button" className="jw-secondary-button" onClick={() => setOrderSelection((current) => current.slice(0, -1))} disabled={!orderSelection.length}>
              Annuler le dernier
            </button>
            <button type="button" className="jw-primary-button" onClick={submitOrderAnswer} disabled={orderSelection.length !== session.options.length || remainingMs <= 0}>
              Valider l’ordre
            </button>
          </div>
        )}
        {joined && currentPlayer?.answeredCurrentQuestion && (
          <div className="jw-answer-confirmation" role="status">
            <span>✓</span> Réponse enregistrée ! Bien joué, {playerName}.
          </div>
        )}
        {joined && <p className="jw-score-line">Ton score : <strong>{currentPlayer?.score || 0} pts</strong></p>}
      </section>
    );
  }

  function renderAdminView() {
    const managingCourses = adminSection === "courses";
    return (
      <main className="jw-admin-page">
        <div className="jw-admin-heading">
          <div>
            <p className="jw-overline">ESPACE PRIVÉ</p>
            <h1>{managingCourses ? "Gestion des cours" : "Gestion des quiz"}</h1>
            <p>{managingCourses ? "Organise les chapitres et les supports PDF." : "Crée, ajuste et publie les défis de ta communauté."}</p>
          </div>
          {adminToken && (managingCourses ? (
            <button className="jw-primary-button" type="button" onClick={() => openCourseEditor()}>
              <span>＋</span> Créer un cours
            </button>
          ) : (
            <button className="jw-primary-button" type="button" onClick={() => openEditor()}>
              <span>＋</span> Créer un quiz
            </button>
          ))}
        </div>
        {!adminToken ? (
          <section className="jw-admin-locked">
            <span className="jw-lock-icon">◈</span>
            <h2>Connexion administrateur</h2>
            <p>Entre le mot de passe dans le champ discret de l’en-tête pour gérer les quiz.</p>
            {adminError && <p className="jw-error-banner" role="alert">{adminError}</p>}
          </section>
        ) : (
          <>
            <div className="jw-admin-tabs" role="tablist" aria-label="Contenu à administrer">
              <button type="button" role="tab" aria-selected={!managingCourses} className={!managingCourses ? "is-current" : ""} onClick={() => setAdminSection("quiz")}>Quiz</button>
              <button type="button" role="tab" aria-selected={managingCourses} className={managingCourses ? "is-current" : ""} onClick={() => setAdminSection("courses")}>Cours & PDF</button>
            </div>
            {adminError && <p className="jw-error-banner" role="alert">{adminError}</p>}
            {managingCourses ? adminCoursesLoading ? (
              <p className="jw-loading">Chargement des cours…</p>
            ) : (
              <section className="jw-admin-list" aria-label="Cours enregistrés">
                {adminCourses.map((course) => (
                  <article className="jw-admin-card" key={course.id}>
                    <div className="jw-admin-card-icon">▤</div>
                    <div className="jw-admin-card-copy">
                      <span>{course.category}</span>
                      <h2>{course.title}</h2>
                      <p>{course.chapters?.length || 0} chapitres · {course.chapters?.filter((chapter) => chapter.pdf).length || 0} PDF</p>
                    </div>
                    <div className="jw-admin-card-actions">
                      <button className="jw-secondary-button" type="button" onClick={() => openCourseEditor(course)}>Modifier</button>
                      <button className="jw-danger-button" type="button" onClick={() => deleteCourse(course)}>Supprimer</button>
                    </div>
                  </article>
                ))}
                {adminCourses.length === 0 && (
                  <div className="jw-admin-empty">
                    <h2>Pas encore de cours</h2>
                    <p>Crée un cours, ajoute des chapitres et associe leurs PDF.</p>
                  </div>
                )}
              </section>
            ) : adminLoading ? (
              <p className="jw-loading">Chargement des quiz…</p>
            ) : (
              <section className="jw-admin-list" aria-label="Quiz enregistrés">
                {adminQuizzes.map((quiz) => (
                  <article className="jw-admin-card" key={quiz.id}>
                    <div className="jw-admin-card-icon">
                      {CATEGORIES.find((item) => item.name === canonicalCategory(quiz.category))?.icon || "✳"}
                    </div>
                    <div className="jw-admin-card-copy">
                      <span>{canonicalCategory(quiz.category)}</span>
                      <h2>{quiz.title}</h2>
                      <p>{quiz.questions?.length || 0} questions · PIN {quiz.pinCode || "—"}</p>
                    </div>
                    <div className="jw-admin-card-actions">
                      <button className="jw-secondary-button" type="button" onClick={() => openEditor(quiz)}>
                        Modifier
                      </button>
                      <button className="jw-danger-button" type="button" onClick={() => deleteQuiz(quiz)}>
                        Supprimer
                      </button>
                    </div>
                  </article>
                ))}
                {adminQuizzes.length === 0 && (
                  <div className="jw-admin-empty">
                    <h2>Pas encore de quiz</h2>
                    <p>Crée ton premier quiz de cinq questions pour démarrer.</p>
                  </div>
                )}
              </section>
            )}
          </>
        )}
      </main>
    );
  }

  function renderEditor() {
    if (!editor) return null;
    return (
      <div className="jw-overlay jw-editor-overlay" onMouseDown={(event) => {
        if (event.target === event.currentTarget && !saving) setEditor(null);
      }}>
        <section className="jw-editor-modal" role="dialog" aria-modal="true" aria-labelledby="editor-title">
          <button className="jw-modal-close" type="button" aria-label="Fermer" onClick={() => setEditor(null)}>×</button>
          <p className="jw-overline">ESPACE ADMIN</p>
          <h2 id="editor-title">{editor.id ? "Modifier le quiz" : "Nouveau quiz"}</h2>
          <form className="jw-editor-form" onSubmit={saveQuiz}>
            <div className="jw-form-grid">
              <label>Titre du quiz
                <input
                  required
                  value={quizDraft.title}
                  onChange={(event) => setQuizDraft({ ...quizDraft, title: event.target.value })}
                />
              </label>
              <label>Catégorie
                <select
                  value={quizDraft.category}
                  onChange={(event) => setQuizDraft({ ...quizDraft, category: event.target.value })}
                >
                  {CATEGORIES.map((item) => <option key={item.name} value={item.name}>{item.name}</option>)}
                </select>
              </label>
            </div>
            <label>Nom de l’animateur
              <input
                required
                value={quizDraft.hostName}
                onChange={(event) => setQuizDraft({ ...quizDraft, hostName: event.target.value })}
              />
            </label>
            <div className="jw-question-editor-list">
              {quizDraft.questions.map((question, questionIndex) => (
                <fieldset className="jw-question-editor" key={questionIndex}>
                  <legend>Question {String(questionIndex + 1).padStart(2, "0")} <span>· 10 secondes</span></legend>
                  <label className="jw-question-prompt">Énoncé
                    <textarea
                      required
                      rows="2"
                      value={question.prompt}
                      onChange={(event) => updateQuestion(questionIndex, "prompt", event.target.value)}
                    />
                  </label>
                  <label>Type de question
                    <select
                      value={question.type}
                      onChange={(event) => updateQuestion(questionIndex, "type", event.target.value)}
                    >
                      <option value="SINGLE_CHOICE">Choix unique</option>
                      <option value="ORDER">Classement / ordre</option>
                      <option value="TRAP">Choix de la mauvaise réponse / piège</option>
                    </select>
                  </label>
                  <div className="jw-option-editor-grid">
                    {question.options.map((option, optionIndex) => (
                      <label key={optionIndex}>
                        <span>Réponse {String.fromCharCode(65 + optionIndex)}</span>
                        <input
                          required
                          value={option}
                          onChange={(event) => updateOption(questionIndex, optionIndex, event.target.value)}
                        />
                      </label>
                    ))}
                  </div>
                  {question.type === "ORDER" ? (
                    <div className="jw-order-editor">
                      {question.correctOrder.map((optionIndex, orderIndex) => (
                        <label key={orderIndex}>Position {orderIndex + 1}
                          <select
                            value={optionIndex}
                            onChange={(event) => updateCorrectOrder(questionIndex, orderIndex, Number(event.target.value))}
                          >
                            {question.options.map((_, answerIndex) => (
                              <option key={answerIndex} value={answerIndex}>
                                Réponse {String.fromCharCode(65 + answerIndex)}
                              </option>
                            ))}
                          </select>
                        </label>
                      ))}
                    </div>
                  ) : (
                    <label className="jw-correct-answer">
                      {question.type === "TRAP" ? "Mauvaise réponse attendue" : "Bonne réponse"}
                      <select
                        value={question.correctOptionIndex}
                        onChange={(event) => updateQuestion(questionIndex, "correctOptionIndex", Number(event.target.value))}
                      >
                        {question.options.map((_, optionIndex) => (
                          <option key={optionIndex} value={optionIndex}>
                            Réponse {String.fromCharCode(65 + optionIndex)}
                          </option>
                        ))}
                      </select>
                    </label>
                  )}
                </fieldset>
              ))}
            </div>
            {adminError && <p className="jw-error-banner" role="alert">{adminError}</p>}
            <div className="jw-editor-footer">
              <span>5 questions · 10 secondes chacune</span>
              <button className="jw-primary-button" type="submit" disabled={saving}>
                {saving ? "Enregistrement…" : "Enregistrer le quiz"}
              </button>
            </div>
          </form>
        </section>
      </div>
    );
  }

  function renderCourseEditor() {
    if (!courseEditor) return null;
    return (
      <div className="jw-overlay jw-editor-overlay" onMouseDown={(event) => {
        if (event.target === event.currentTarget && !saving) setCourseEditor(null);
      }}>
        <section className="jw-editor-modal" role="dialog" aria-modal="true" aria-labelledby="course-editor-title">
          <button className="jw-modal-close" type="button" aria-label="Fermer" onClick={() => setCourseEditor(null)}>×</button>
          <p className="jw-overline">ESPACE ADMIN · COURS</p>
          <h2 id="course-editor-title">{courseEditor.id ? "Modifier le cours" : "Nouveau cours"}</h2>
          <form className="jw-editor-form" onSubmit={saveCourse}>
            <div className="jw-form-grid">
              <label>Titre du cours
                <input required value={courseDraft.title} onChange={(event) => setCourseDraft({ ...courseDraft, title: event.target.value })} />
              </label>
              <label>Catégorie
                <select value={courseDraft.category} onChange={(event) => setCourseDraft({ ...courseDraft, category: event.target.value })}>
                  {COURSE_CATEGORIES.map((category) => <option key={category.name} value={category.name}>{category.name}</option>)}
                </select>
              </label>
            </div>
            <label>Description
              <textarea rows="2" value={courseDraft.description || ""} onChange={(event) => setCourseDraft({ ...courseDraft, description: event.target.value })} />
            </label>
            <div className="jw-course-chapters">
              {courseDraft.chapters.map((chapter, index) => (
                <fieldset className="jw-question-editor" key={chapter.id}>
                  <legend>Chapitre {String(index + 1).padStart(2, "0")}</legend>
                  <label>Titre du chapitre
                    <input required value={chapter.title} onChange={(event) => updateChapter(index, "title", event.target.value)} />
                  </label>
                  <label>Résumé
                    <textarea rows="2" value={chapter.description || ""} onChange={(event) => updateChapter(index, "description", event.target.value)} />
                  </label>
                  {chapter.pdf && !chapter.removePdf && (
                    <div className="jw-existing-pdf">
                      <span>PDF actuel : <strong>{chapter.pdf.filename}</strong> · {Math.ceil(chapter.pdf.size / 1024)} Ko</span>
                      <button className="jw-danger-button" type="button" onClick={() => updateChapter(index, "removePdf", true)}>Retirer le PDF</button>
                    </div>
                  )}
                  {chapter.removePdf && <p className="jw-pdf-removed">Le PDF sera retiré à l’enregistrement.</p>}
                  <label>Support PDF (20 Mo maximum)
                    <input
                      type="file"
                      accept="application/pdf,.pdf"
                      onChange={(event) => {
                        updateChapter(index, "file", event.target.files?.[0] || null);
                        updateChapter(index, "removePdf", false);
                      }}
                    />
                  </label>
                  {courseDraft.chapters.length > 1 && (
                    <button className="jw-danger-button" type="button" onClick={() => setCourseDraft((current) => ({
                      ...current,
                      chapters: current.chapters.filter((_, chapterIndex) => chapterIndex !== index),
                    }))}>Supprimer ce chapitre</button>
                  )}
                </fieldset>
              ))}
            </div>
            <button className="jw-secondary-button" type="button" onClick={() => setCourseDraft((current) => ({
              ...current,
              chapters: [...current.chapters, createChapter()],
            }))}>＋ Ajouter un chapitre</button>
            {adminError && <p className="jw-error-banner" role="alert">{adminError}</p>}
            <div className="jw-editor-footer">
              <span>PDF stockés dans MongoDB GridFS</span>
              <button className="jw-primary-button" type="submit" disabled={saving}>
                {saving ? "Enregistrement…" : "Enregistrer le cours"}
              </button>
            </div>
          </form>
        </section>
      </div>
    );
  }

  function renderCoursesView() {
    return (
      <main className="jw-courses-page">
        <section className="jw-courses-hero">
          <p className="jw-overline">APPRENDRE À SON RYTHME</p>
          <h1>Les cours qui font avancer.</h1>
          <p>Des supports informatiques accessibles pour lire, réviser et télécharger.</p>
        </section>
        {courseError && <p className="jw-error-banner" role="alert">{courseError}</p>}
        {loadingCourses ? <p className="jw-loading">Chargement des cours…</p> : (
          <div className="jw-course-categories">
            {COURSE_CATEGORIES.map((category) => {
              const categoryCourses = courses.filter((course) => course.category === category.name);
              return (
                <section className="jw-course-category" key={category.name}>
                  <div className="jw-section-heading">
                    <div><p className="jw-overline">0{COURSE_CATEGORIES.indexOf(category) + 1} · COURS</p><h2>{category.name}</h2></div>
                    <span>{categoryCourses.length} cours</span>
                  </div>
                  <div className="jw-course-grid">
                    {categoryCourses.map((course) => (
                      <article className="jw-course-card" key={course.id}>
                        <p>{course.category}</p>
                        <h3>{course.title}</h3>
                        {course.description && <span className="jw-course-description">{course.description}</span>}
                        <div className="jw-course-chapter-list">
                          {(course.chapters || []).map((chapter) => (
                            <div className="jw-course-chapter" key={chapter.id}>
                              <div><strong>{chapter.title}</strong>{chapter.description && <span>{chapter.description}</span>}</div>
                              {chapter.pdf ? (
                                <div className="jw-course-pdf-actions">
                                  <a href={`${API}/api/courses/${encodeURIComponent(course.id)}/chapters/${encodeURIComponent(chapter.id)}/pdf`} target="_blank" rel="noreferrer">Lire</a>
                                  <a href={`${API}/api/courses/${encodeURIComponent(course.id)}/chapters/${encodeURIComponent(chapter.id)}/pdf?download=true`}>Télécharger</a>
                                </div>
                              ) : <span className="jw-no-pdf">Support à venir</span>}
                            </div>
                          ))}
                        </div>
                      </article>
                    ))}
                    {categoryCourses.length === 0 && <p className="jw-empty-courses">Les cours de cette catégorie arrivent bientôt.</p>}
                  </div>
                </section>
              );
            })}
          </div>
        )}
      </main>
    );
  }

  function renderGameModal() {
    if (!sessionPin) return null;
    const isHost = gameMode === "host";
    return (
      <div className="jw-overlay jw-game-overlay">
        <section className={`jw-game-modal${isHost ? " is-host" : " is-player"}`} role="dialog" aria-modal="true" aria-labelledby="game-title">
          <button className="jw-modal-close" type="button" aria-label="Fermer la partie" onClick={closeGame}>×</button>
          {isHost && (
            <aside className="jw-host-share">
              <p className="jw-overline">REJOIGNEZ LA PARTIE</p>
              <canvas className="jw-qr-canvas" ref={qrRef} aria-label="QR code de participation" />
              {PUBLIC_APP_URL && (
                <button className="jw-secondary-button" type="button" onClick={copyJoinLink}>
                  {linkCopied ? "Lien copié ✓" : "Copier le lien"}
                </button>
              )}
              <span className="jw-pin-caption">CODE PIN</span>
              <strong className="jw-pin-number">{sessionPin}</strong>
              <p>Scanne le code ou saisis le PIN sur ton téléphone.</p>
              <span className="jw-pin-caption">LIEN EXACT DU QR</span>
              <span className="jw-share-address">
                {PUBLIC_APP_URL
                  ? playerJoinUrl(sessionPin)
                  : "Configure une URL publique/LAN pour générer le QR."}
              </span>
              <span className="jw-pin-caption">BASE API UTILISÉE</span>
              <span className="jw-share-address">{API || window.location.origin}</span>
            </aside>
          )}
          <div className="jw-game-main">
            {gameError && <p className="jw-error-banner" role="alert">{gameError}</p>}
            {isHost ? (
              <>
                <p className="jw-overline">ANIMATEUR · PIN {sessionPin}</p>
                <h2 id="game-title">{session?.quizTitle || "Prépare ta partie"}</h2>
                {gameBusy && !session ? (
                  <p className="jw-loading">Ouverture de la salle…</p>
                ) : session?.status === "LOBBY" ? (
                  <section className="jw-host-lobby">
                    <span className="jw-lobby-pulse" />
                    <h3>La salle est ouverte !</h3>
                    <p>{session.players.length} joueur{session.players.length === 1 ? "" : "s"} connecté{session.players.length === 1 ? "" : "s"} · en attente du départ</p>
                    <div className="jw-lobby-chips">
                      {session.players.map((player) => <span key={player.nickname}>{player.nickname}</span>)}
                      {session.players.length === 0 && <span className="jw-muted-chip">Les joueurs apparaîtront ici</span>}
                    </div>
                    <button className="jw-primary-button jw-start-button" type="button" onClick={startGame} disabled={gameBusy}>
                      {gameBusy ? "Démarrage…" : "Démarrer le quiz"} <span>→</span>
                    </button>
                  </section>
                ) : session?.status === "QUESTION_ACTIVE" ? (
                  <>
                    {renderQuestion()}
                    <section className="jw-host-rank">
                      <h3>Classement en direct</h3>
                      {renderLeaderboard()}
                    </section>
                  </>
                ) : session?.status === "FINISHED" ? (
                  <section className="jw-final">
                    <span className="jw-final-illustration" aria-hidden="true">
                      <img src={heroArt} alt="" onError={(event) => { event.currentTarget.hidden = true; }} />
                      <span>✦</span>
                    </span>
                    <p className="jw-overline">FIN DE LA PARTIE</p>
                    <h3>Le podium du jour</h3>
                    {renderLeaderboard(true)}
                    <section className="jw-all-histories" aria-label="Historique détaillé des joueurs">
                      <h3>Historique par joueur</h3>
                      {sortedPlayers.map((player, index) => (
                        <details className="jw-history-player" key={player.nickname} open={index === 0}>
                          <summary>{player.nickname || "Joueur"} · {(Number(player.score) || 0).toLocaleString("fr-FR")} pts</summary>
                          {renderPlayerHistory(player)}
                        </details>
                      ))}
                    </section>
                  </section>
                ) : (
                  <p className="jw-loading">Initialisation du jeu…</p>
                )}
              </>
            ) : (
              <>
                {!joined ? (
                  <form className="jw-join-form" onSubmit={joinGame}>
                    <span className="jw-player-mark"><img src={heroArt} alt="" onError={(event) => { event.currentTarget.hidden = true; }} /><span>✦</span></span>
                    <p className="jw-overline">TU ES INVITÉ·E</p>
                    <h2 id="game-title">Prêt·e à jouer ?</h2>
                    <p className="jw-join-pin">PIN <strong>{sessionPin}</strong></p>
                    <label htmlFor="player-name">Choisis ton pseudo</label>
                    <input
                      id="player-name"
                      autoComplete="nickname"
                      autoCapitalize="words"
                      maxLength={24}
                      required
                      value={playerName}
                      onChange={(event) => setPlayerName(event.target.value)}
                    />
                    <button className="jw-primary-button jw-join-button" type="submit" disabled={gameBusy}>
                      {gameBusy ? "Connexion…" : "Rejoindre la partie"} <span>→</span>
                    </button>
                  </form>
                ) : (
                  <>
                    <p className="jw-overline">À TOI DE JOUER · {session?.quizTitle || "JA WEB"}</p>
                    <h2 id="game-title" className="jw-mobile-game-title">Salut {playerName} !</h2>
                    {session?.status === "LOBBY" && (
                      <div className="jw-waiting">
                        <span className="jw-waiting-icon">✦</span>
                        <h3>Tu es dans la partie !</h3>
                        <p>Garde cette page ouverte. L’animateur va bientôt lancer le quiz.</p>
                        <span className="jw-waiting-count">{session.players.length} joueur{session.players.length === 1 ? "" : "s"} dans la salle</span>
                      </div>
                    )}
                    {session?.status === "QUESTION_ACTIVE" && renderQuestion()}
                    {session?.status === "FINISHED" && (
                      <section className="jw-final">
                        <span className="jw-final-illustration" aria-hidden="true">
                          <img src={heroArt} alt="" onError={(event) => { event.currentTarget.hidden = true; }} />
                          <span>✦</span>
                        </span>
                        <p className="jw-overline">BRAVO {playerName.toUpperCase()} !</p>
                        <h3>Classement final</h3>
                        <p className="jw-final-score">Ton score : <strong>{currentPlayer?.score || 0} pts</strong></p>
                        {renderLeaderboard(true)}
                        {currentPlayer && renderPlayerHistory(currentPlayer)}
                      </section>
                    )}
                    {!session && <p className="jw-loading">Connexion à la salle…</p>}
                    {session && !["LOBBY", "QUESTION_ACTIVE", "FINISHED"].includes(session.status) && (
                      <p className="jw-loading">Synchronisation de la partie…</p>
                    )}
                  </>
                )}
              </>
            )}
          </div>
        </section>
      </div>
    );
  }

  return (
    <div className="jw-app">
      {renderHeader()}
      {adminView ? renderAdminView() : pageView === "courses" ? renderCoursesView() : (
        <main className="jw-home">
          <section className="jw-hero">
            <div className="jw-hero-copy">
              <span className="jw-hero-pill"><i /> LE QUIZ QUI RASSEMBLE</span>
              <h1>Les bonnes réponses.<br /><em>Les grands moments.</em></h1>
              <p>Choisis ton univers, rassemble tes amis et découvre qui a le meilleur buzzer.</p>
              <button className="jw-primary-button jw-hero-button" type="button" onClick={() => {
                document.getElementById("jw-categories")?.scrollIntoView({ behavior: "smooth" });
              }}>
                Choisir une catégorie <span>↓</span>
              </button>
              <div className="jw-hero-note"><span>✦</span> Gratuit · Rapide · À plusieurs</div>
            </div>
            <div className="jw-hero-art" aria-hidden="true">
              <span className="jw-art-star star-one">✦</span>
              <span className="jw-art-star star-two">✳</span>
              <div className="jw-art-card jw-art-main-card">
                <span className="jw-art-small">SCORE</span>
                <strong>9,850</strong>
                <span className="jw-art-progress"><i /></span>
                <span className="jw-art-card-foot">TU ES EN TÊTE !</span>
              </div>
              <div className="jw-art-card jw-art-float-card">
                <span>⚡</span><strong>+1,000</strong><small>PAR BONNE RÉPONSE</small>
              </div>
              <span className="jw-art-orbit" />
            </div>
          </section>

          <section className="jw-category-section" id="jw-categories">
            <div className="jw-section-heading">
              <div>
                <p className="jw-overline">À TOI DE CHOISIR</p>
                <h2>Quel est ton terrain de jeu ?</h2>
              </div>
              <span>5 univers · 5 questions · 10 secondes par réponse</span>
            </div>
            <div className="jw-category-grid">
              {CATEGORIES.map((item, index) => {
                const count = quizzes.filter((quiz) => canonicalCategory(quiz.category) === item.name).length;
                return (
                  <button
                    className={`jw-category-card ${item.className}`}
                    key={item.name}
                    type="button"
                    onClick={() => setCategoryModal(item.name)}
                  >
                    <span className="jw-category-number">0{index + 1}</span>
                    <span className="jw-category-icon">{item.icon}</span>
                    <span className="jw-category-illustration" aria-hidden="true">
                      <img src={heroArt} alt="" onError={(event) => { event.currentTarget.hidden = true; }} />
                      <span>{item.icon}</span>
                    </span>
                    <span className="jw-category-eyebrow">{item.eyebrow}</span>
                    <strong>{item.name}</strong>
                    <span className="jw-category-description">{item.description}</span>
                    <span className="jw-category-bottom">
                      <span>{loadingQuizzes ? "…" : `${count} quiz disponible${count === 1 ? "" : "s"}`}</span>
                      <i>↗</i>
                    </span>
                  </button>
                );
              })}
            </div>
            {homeError && <p className="jw-error-banner" role="alert">{homeError}</p>}
            <div className="jw-pin-join">
              <span className="jw-pin-icon">#</span>
              <div><strong>Tu as déjà un code ?</strong><span>Entre directement dans la partie.</span></div>
              <form onSubmit={choosePin}>
                <label className="visually-hidden" htmlFor="home-pin">Code PIN de la partie</label>
                <input id="home-pin" name="pin" inputMode="numeric" autoComplete="one-time-code" maxLength={6} pattern="[0-9]{6}" placeholder="000 000" required />
                <button type="submit" aria-label="Rejoindre par PIN">Rejoindre <span>→</span></button>
              </form>
            </div>
          </section>

          <section className="jw-how">
            <p className="jw-overline">COMMENT ÇA MARCHE</p>
            <div className="jw-how-grid">
              <article><span>01</span><h3>Choisis ton quiz</h3><p>Cinq catégories, un défi qui te ressemble.</p></article>
              <article><span>02</span><h3>Scanne et rejoins</h3><p>Un pseudo, un QR code, et tout le monde est prêt.</p></article>
              <article><span>03</span><h3>Réponds vite !</h3>              <p>Dix secondes pour marquer un maximum de points.</p></article>
            </div>
          </section>
        </main>
      )}
      <footer className="jw-footer"><span className="jw-brand-icon">J</span><span>jaweb<span className="jw-brand-dot">.</span></span><small>La curiosité est un sport d’équipe.</small></footer>

      {categoryModal && (
        <div className="jw-overlay" onMouseDown={(event) => {
          if (event.target === event.currentTarget) setCategoryModal("");
        }}>
          <section className="jw-category-modal" role="dialog" aria-modal="true" aria-labelledby="category-title">
            <button className="jw-modal-close" type="button" aria-label="Fermer" onClick={() => setCategoryModal("")}>×</button>
            <div className={`jw-modal-category-icon ${selectedCategory?.className}`}>{selectedCategory?.icon}</div>
            <p className="jw-overline">{selectedCategory?.eyebrow}</p>
            <h2 id="category-title">{categoryModal}</h2>
            <p className="jw-modal-intro">Choisis un quiz pour ouvrir une salle et inviter tes joueurs.</p>
            {loadingQuizzes ? (
              <p className="jw-loading">Chargement des quiz…</p>
            ) : categoryQuizzes.length > 0 ? (
              <div className="jw-modal-quiz-list">
                {categoryQuizzes.map((quiz, index) => (
                  <article className="jw-modal-quiz" key={quiz.id}>
                    <span className="jw-modal-quiz-number">{String(index + 1).padStart(2, "0")}</span>
                    <div>
                      <h3>{quiz.title}</h3>
                      <p>{quiz.questionCount || 5} questions <span>·</span> 10 sec / question</p>
                    </div>
                    <button type="button" onClick={() => openGame(quiz)} aria-label={`Lancer ${quiz.title}`}>
                      Jouer <span>→</span>
                    </button>
                  </article>
                ))}
              </div>
            ) : (
              <div className="jw-no-quizzes">
                <p>Aucun quiz dans cette catégorie pour le moment.</p>
                {adminToken && <button className="jw-secondary-button" type="button" onClick={() => {
                const category = categoryModal;
                setCategoryModal("");
                navigateAdmin();
                setQuizDraft(blankQuiz(category));
                setEditor({ id: null });
                }}>Créer un quiz ici</button>}
              </div>
            )}
          </section>
        </div>
      )}
      {renderEditor()}
      {renderCourseEditor()}
      {renderGameModal()}
    </div>
  );
}

export default App;
