import { useRef, useState } from "react";
import { Alert, Button, Card, Form, Stack } from "react-bootstrap";
import { useTranslation } from "react-i18next";
import { apiErrorMessage } from "../../util/ApiError";
import { ApiException, RESTImportApi, type ApiImportResult } from "opendcs-api";
import { useApi } from "../../contexts/app/ApiContext";
import "./ImportPage.css";

const formatSize = (bytes: number, locale: string) => {
  const mib = bytes >= 1024 ** 2;
  const size = bytes / (mib ? 1024 ** 2 : 1024);
  return `${size.toLocaleString(locale, { maximumFractionDigits: 2 })} ${mib ? "MiB" : "KiB"}`;
};

export const ImportPage = () => {
  const [t, i18n] = useTranslation("administration");
  const { conf, org } = useApi();
  const [file, setFile] = useState<File | null>(null);
  const [preview, setPreview] = useState<ApiImportResult>();
  const [result, setResult] = useState<ApiImportResult>();
  const [busy, setBusy] = useState(false);
  const [keepOld, setKeepOld] = useState(false);
  const [createTimeSeries, setCreateTimeSeries] = useState(false);
  const [dragActive, setDragActive] = useState(false);
  const [error, setError] = useState("");
  const fileInputRef = useRef<HTMLInputElement>(null);
  const computations = preview?.importType === "computations";
  const xml = computations || preview?.importType === "decodes";

  const selectFile = (files: FileList | null) => {
    if (busy) return;
    setPreview(undefined);
    setResult(undefined);
    setKeepOld(false);
    setCreateTimeSeries(false);
    setError("");
    if (files?.length !== 1 || files[0].size > 10 * 1024 * 1024) {
      setFile(null);
      if (fileInputRef.current) fileInputRef.current.value = "";
      if (files?.length) setError(t("invalidFile"));
      return;
    }
    if (fileInputRef.current && fileInputRef.current.files !== files) {
      fileInputRef.current.files = files;
    }
    setFile(files[0]);
  };

  const requestError = (err: unknown) => {
    const expired = err instanceof ApiException && err.code === 404;
    const fallback = expired ? t("expired") : t("importFailed");
    return apiErrorMessage(err, preview ? fallback : t("previewFailed"));
  };

  const submit = async () => {
    if (!file || busy) return;
    const api = new RESTImportApi(conf);
    setBusy(true);
    setError("");
    setResult(undefined);
    try {
      if (preview?.uploadId) {
        setResult(
          await api.confirmImport(
            org,
            preview.uploadId,
            xml ? keepOld : undefined,
            computations ? createTimeSeries : undefined,
          ),
        );
        setPreview(undefined);
      } else {
        const data = await api.previewUpload(org, await file.text());
        if (data.success && data.uploadId && data.importType) setPreview(data);
        else setError(data.message || t("previewFailed"));
      }
    } catch (err) {
      setPreview(undefined);
      setError(requestError(err));
    } finally {
      setBusy(false);
    }
  };

  return (
    <>
      <h1 className="h4 mb-3">{t("importTitle")}</h1>
      <Card className="mb-3">
        <Card.Body>
          <div
            className={`border border-2 rounded p-4 text-center mb-3 ${dragActive ? "border-primary bg-primary-subtle" : "border-secondary-subtle"}`}
            onDragOver={(event) => {
              event.preventDefault();
              event.dataTransfer.dropEffect = "copy";
              setDragActive(true);
            }}
            onDragLeave={() => setDragActive(false)}
            onDrop={(event) => {
              event.preventDefault();
              setDragActive(false);
              selectFile(event.dataTransfer.files);
            }}
          >
            <p className="mb-1 fw-semibold">{t("dropFile")}</p>
            <p className="text-body-secondary mb-0">{t("fileHint")}</p>
          </div>
          <Form.Group controlId="import-file">
            <Form.Label>{t("chooseFile")}</Form.Label>
            <Form.Control
              ref={fileInputRef}
              type="file"
              disabled={busy}
              onChange={(event) => {
                const input = event.currentTarget as HTMLInputElement;
                selectFile(input.files);
              }}
            />
          </Form.Group>
          {error && (
            <Alert variant="danger" className="mt-3 mb-0">
              {error}
            </Alert>
          )}
          {file && (
            <p className="mt-3 mb-0 text-break">
              {t("selectedFile", {
                name: file.name,
                size: formatSize(file.size, i18n.language),
              })}
            </p>
          )}

          {preview && (
            <div className="mt-3" aria-live="polite">
              <h2 className="h5">
                {t("preview")} — {t(preview.importType ?? "")}
              </h2>
              <ul>
                {Object.entries(preview.counts ?? {}).map(([name, count]) => (
                  <li key={name}>
                    {name}: {count}
                  </li>
                ))}
              </ul>
              {preview.firstSampleTime && (
                <p>
                  {preview.firstSampleTime} – {preview.lastSampleTime}
                </p>
              )}
              {preview.warnings?.map((warning, i) => (
                <Alert key={i} variant="warning">
                  {warning}
                </Alert>
              ))}
              {xml && (
                <Form.Check
                  className="import-option fs-5 mb-2"
                  id="keepOld"
                  label={t("keepOld")}
                  disabled={busy}
                  checked={keepOld}
                  onChange={(e) => setKeepOld(e.target.checked)}
                />
              )}
              {computations && (
                <Form.Check
                  className="import-option fs-5 mb-2"
                  id="createTimeSeries"
                  label={t("createTimeSeries")}
                  disabled={busy}
                  checked={createTimeSeries}
                  onChange={(e) => setCreateTimeSeries(e.target.checked)}
                />
              )}
            </div>
          )}
          {result && (
            <Alert
              className="mt-3"
              variant={result.success ? "success" : "danger"}
              style={{ whiteSpace: "pre-wrap" }}
            >
              {result.message}
            </Alert>
          )}
          <Stack direction="horizontal" gap={2} className="mt-3">
            <Button disabled={!file || busy} onClick={submit}>
              {busy && <span className="spinner-border spinner-border-sm me-2" />}
              {preview ? t("import") : t("preview")}
            </Button>
            {file && (
              <Button
                variant="outline-secondary"
                disabled={busy}
                onClick={() => selectFile(null)}
              >
                {t("clear")}
              </Button>
            )}
          </Stack>
        </Card.Body>
      </Card>
    </>
  );
};
