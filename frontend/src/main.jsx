import { Component, StrictMode } from "react";
import { createRoot } from "react-dom/client";
import App from "./App.jsx";
import "./App.css";
import "./Jaweb.css";

class RenderErrorBoundary extends Component {
  state = { error: null };

  static getDerivedStateFromError(error) {
    return { error };
  }

  componentDidCatch(error, errorInfo) {
    console.error("Jaweb failed to render.", error, errorInfo);
  }

  render() {
    if (!this.state.error) return this.props.children;

    return (
      <main
        role="alert"
        style={{
          boxSizing: "border-box",
          minHeight: "100dvh",
          padding: "24px",
          background: "#f7f5fc",
          color: "#242033",
          fontFamily: "system-ui, sans-serif",
        }}
      >
        <section
          style={{
            maxWidth: "560px",
            margin: "8vh auto",
            padding: "24px",
            border: "1px solid #e5def4",
            borderRadius: "16px",
            background: "#fff",
            overflowWrap: "anywhere",
          }}
        >
          <h1 style={{ fontSize: "1.4rem" }}>Jaweb n’a pas pu afficher cette page</h1>
          <p>{this.state.error?.message || "Erreur de rendu inconnue."}</p>
          <p><strong>URL ouverte :</strong> {window.location.href}</p>
          <button type="button" onClick={() => window.location.reload()}>
            Recharger la page
          </button>
        </section>
      </main>
    );
  }
}

createRoot(document.getElementById("root")).render(
  <StrictMode>
    <RenderErrorBoundary>
      <App />
    </RenderErrorBoundary>
  </StrictMode>
);
