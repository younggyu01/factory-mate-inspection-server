package com.hanium.smartglass.application.analyze;

import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import com.hanium.smartglass.api.analyze.dto.AnalyzeExperimentResponse;
import com.hanium.smartglass.api.analyze.dto.AnalyzeFeatureContributionResponse;
import com.hanium.smartglass.api.analyze.dto.AnalyzeResultResponse;
import com.hanium.smartglass.api.analyze.dto.AnalyzeSourceResponse;
import com.hanium.smartglass.integration.lstm.client.LstmClient;
import com.hanium.smartglass.integration.lstm.dto.LstmPredictResponse;
import com.hanium.smartglass.integration.lstm.exception.LstmConnectivityException;
import com.hanium.smartglass.integration.lstm.exception.LstmHttpException;
import com.hanium.smartglass.integration.lstm.exception.LstmInvalidResponseException;
import org.springframework.core.io.AbstractResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

@Service
public class AnalyzeExperimentService {

    private static final int SHA_256_BUFFER_SIZE = 8192;

    private final LstmClient lstmClient;

    public AnalyzeExperimentService(LstmClient lstmClient) {
        this.lstmClient = lstmClient;
    }

    public AnalyzeExperimentResponse analyze(
            String equipmentId,
            MultipartFile file,
            String correlationId
    ) {
        String resolvedCorrelationId = resolveCorrelationId(correlationId);

        validateEquipmentId(equipmentId, resolvedCorrelationId);
        String safeFilename = validateFileAndResolveSafeFilename(file, resolvedCorrelationId);
        AnalyzeSourceResponse source = createSourceProvenance(file, safeFilename, resolvedCorrelationId);
        Resource experimentCsv = new MultipartFileResource(file, safeFilename);

        LstmPredictResponse prediction = predict(experimentCsv, resolvedCorrelationId);
        String inferenceId = UUID.randomUUID().toString();

        return new AnalyzeExperimentResponse(
                resolvedCorrelationId,
                inferenceId,
                equipmentId,
                source,
                toAnalyzeResult(prediction));
    }

    private static String resolveCorrelationId(String correlationId) {
        return StringUtils.hasText(correlationId)
                ? correlationId
                : UUID.randomUUID().toString();
    }

    private static void validateEquipmentId(String equipmentId, String correlationId) {
        if (!StringUtils.hasText(equipmentId)) {
            throw new AnalyzeException(AnalyzeErrorCode.INVALID_ANALYZE_REQUEST, correlationId);
        }
    }

    private static String validateFileAndResolveSafeFilename(
            MultipartFile file,
            String correlationId
    ) {
        if (file == null || file.isEmpty()) {
            throw new AnalyzeException(AnalyzeErrorCode.INVALID_ANALYZE_REQUEST, correlationId);
        }

        String originalFilename = file.getOriginalFilename();
        if (!StringUtils.hasText(originalFilename)) {
            throw new AnalyzeException(AnalyzeErrorCode.INVALID_ANALYZE_REQUEST, correlationId);
        }

        String safeFilename = StringUtils.getFilename(StringUtils.cleanPath(originalFilename));
        if (!StringUtils.hasText(safeFilename)
                || ".".equals(safeFilename)
                || "..".equals(safeFilename)) {
            throw new AnalyzeException(AnalyzeErrorCode.INVALID_ANALYZE_REQUEST, correlationId);
        }

        return safeFilename;
    }

    private static AnalyzeSourceResponse createSourceProvenance(
            MultipartFile file,
            String safeFilename,
            String correlationId
    ) {
        try (InputStream inputStream = file.getInputStream()) {
            MessageDigest messageDigest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[SHA_256_BUFFER_SIZE];
            int bytesRead;
            while ((bytesRead = inputStream.read(buffer)) != -1) {
                messageDigest.update(buffer, 0, bytesRead);
            }

            String sha256 = HexFormat.of()
                    .withUpperCase()
                    .formatHex(messageDigest.digest());
            return new AnalyzeSourceResponse(safeFilename, sha256, file.getSize());
        } catch (IOException | NoSuchAlgorithmException exception) {
            throw new AnalyzeException(
                    AnalyzeErrorCode.ANALYZE_PROCESSING_ERROR,
                    correlationId,
                    exception);
        }
    }

    private LstmPredictResponse predict(Resource experimentCsv, String correlationId) {
        try {
            return lstmClient.predict(experimentCsv);
        } catch (LstmHttpException exception) {
            throw mapHttpException(exception, correlationId);
        } catch (LstmConnectivityException exception) {
            throw new AnalyzeException(
                    AnalyzeErrorCode.LSTM_UNAVAILABLE,
                    correlationId,
                    exception);
        } catch (LstmInvalidResponseException exception) {
            throw new AnalyzeException(
                    AnalyzeErrorCode.LSTM_INVALID_RESPONSE,
                    correlationId,
                    exception);
        }
    }

    private static AnalyzeException mapHttpException(
            LstmHttpException exception,
            String correlationId
    ) {
        int upstreamStatus = exception.statusCode();
        AnalyzeErrorCode errorCode;
        if (upstreamStatus == 400) {
            errorCode = AnalyzeErrorCode.LSTM_INPUT_REJECTED;
        } else if (upstreamStatus == 503) {
            errorCode = AnalyzeErrorCode.LSTM_UNAVAILABLE;
        } else {
            errorCode = AnalyzeErrorCode.LSTM_UPSTREAM_ERROR;
        }

        return new AnalyzeException(errorCode, correlationId, upstreamStatus, exception);
    }

    private static AnalyzeResultResponse toAnalyzeResult(LstmPredictResponse prediction) {
        List<AnalyzeFeatureContributionResponse> contributions = prediction.featureContributions()
                .stream()
                .map(contribution -> new AnalyzeFeatureContributionResponse(
                        contribution.feature(),
                        contribution.error(),
                        contribution.zScore()))
                .toList();

        return new AnalyzeResultResponse(
                prediction.predictedLabel(),
                prediction.predictedLabelText(),
                prediction.score(),
                prediction.threshold(),
                prediction.method(),
                contributions,
                prediction.modelVersion(),
                prediction.mlflowRunId());
    }

    private static final class MultipartFileResource extends AbstractResource {

        private final MultipartFile multipartFile;
        private final String filename;

        private MultipartFileResource(MultipartFile multipartFile, String filename) {
            this.multipartFile = multipartFile;
            this.filename = filename;
        }

        @Override
        public boolean exists() {
            return true;
        }

        @Override
        public InputStream getInputStream() throws IOException {
            return multipartFile.getInputStream();
        }

        @Override
        public String getFilename() {
            return filename;
        }

        @Override
        public long contentLength() {
            return multipartFile.getSize();
        }

        @Override
        public String getDescription() {
            return "multipart file resource [" + filename + "]";
        }
    }
}
