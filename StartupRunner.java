package com.example.webhookclient;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.http.*;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestTemplate;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Scanner;

@Component
public class StartupRunner implements ApplicationRunner {

  private final RestTemplate restTemplate;
  private final ObjectMapper objectMapper = new ObjectMapper();

  @Autowired
  public StartupRunner(RestTemplate restTemplate) {
    this.restTemplate = restTemplate;
  }

  private String extractFirst(JsonNode root, String... keys) {
    if (root == null || root.isMissingNode() || root.isNull()) return null;
    for (String k : keys) {
      JsonNode node = root.path(k);
      if (!node.isMissingNode() && !node.isNull() && node.asText().length() > 0) return node.asText();
    }
    JsonNode data = root.path("data");
    if (!data.isMissingNode() && !data.isNull()) {
      for (String k : keys) {
        JsonNode node = data.path(k);
        if (!node.isMissingNode() && !node.isNull() && node.asText().length() > 0) return node.asText();
      }
    }
    return null;
  }

  @Override
  public void run(ApplicationArguments args) throws Exception {
    String baseUrl = Optional.ofNullable(System.getenv("API_BASE"))
            .orElse("https://bfhldevapigw.healthrx.co.in");

    String genEndpoint = baseUrl + "/hiring/generateWebhook/JAVA";
    String testEndpoint = baseUrl + "/hiring/testWebhook/JAVA";

    // DEFAULTS (your provided payload)
    String name  = Optional.ofNullable(System.getenv("NAME")).orElse("Dyutir Sai Sanka");
    String regNo = Optional.ofNullable(System.getenv("REGNO")).orElse("22BEC0334");
    String email = Optional.ofNullable(System.getenv("EMAIL")).orElse("dyutir.2022@vitstudent.ac.in");

    Map<String,String> payload = new HashMap<>();
    payload.put("name", name);
    payload.put("regNo", regNo);
    payload.put("email", email);

    HttpHeaders headers = new HttpHeaders();
    headers.setContentType(MediaType.APPLICATION_JSON);
    HttpEntity<Map<String,String>> request = new HttpEntity<>(payload, headers);

    System.out.println("POST -> " + genEndpoint);
    System.out.println("Payload: " + payload);

    ResponseEntity<String> response;
    try {
      response = restTemplate.postForEntity(genEndpoint, request, String.class);
    } catch (Exception ex) {
      System.err.println("generateWebhook call failed: " + ex.getMessage());
      ex.printStackTrace();
      return;
    }

    System.out.println("generateWebhook status: " + response.getStatusCode());
    System.out.println("Raw response:");
    System.out.println(response.getBody());

    JsonNode root = objectMapper.readTree(response.getBody() == null ? "{}" : response.getBody());
    String webhookUrl = extractFirst(root, "webhook", "webhookUrl", "webhook_url", "url");
    String accessToken = extractFirst(root, "accessToken", "access_token", "token", "jwt");

    System.out.println("Parsed webhookUrl: " + webhookUrl);
    System.out.println("Parsed accessToken: " + (accessToken == null ? "<not found>" : "(found)"));

    if (accessToken == null) {
      System.err.println("No accessToken found. Inspect raw JSON above and adapt keys if needed. Exiting.");
      return;
    }

    // finalQuery: read from env or prompt
    String finalQuery = System.getenv("FINAL_QUERY");
    if (finalQuery == null || finalQuery.trim().isEmpty()) {
      System.out.println("Paste your final SQL query now and press ENTER:");
      Scanner sc = new Scanner(System.in);
      finalQuery = sc.nextLine();
      if (finalQuery == null || finalQuery.trim().isEmpty()) {
        System.out.println("No final query provided. Exiting.");
        return;
      }
    } else {
      System.out.println("Using FINAL_QUERY from environment.");
    }

    Map<String,String> submitBody = new HashMap<>();
    submitBody.put("finalQuery", finalQuery);
    HttpHeaders authHeaders = new HttpHeaders();
    authHeaders.setContentType(MediaType.APPLICATION_JSON);
    authHeaders.set("Authorization", "Bearer " + accessToken);
    HttpEntity<Map<String,String>> submitReq = new HttpEntity<>(submitBody, authHeaders);

    try {
      ResponseEntity<String> submitResp = restTemplate.postForEntity(testEndpoint, submitReq, String.class);
      System.out.println("testWebhook response: " + submitResp.getStatusCode());
      System.out.println(submitResp.getBody());
    } catch (HttpClientErrorException.Unauthorized ua) {
      System.err.println("401 Unauthorized with 'Bearer ' prefix; retrying with raw token (no Bearer).");
      try {
        authHeaders.set("Authorization", accessToken);
        submitReq = new HttpEntity<>(submitBody, authHeaders);
        ResponseEntity<String> submitResp2 = restTemplate.postForEntity(testEndpoint, submitReq, String.class);
        System.out.println("testWebhook response (raw token): " + submitResp2.getStatusCode());
        System.out.println(submitResp2.getBody());
      } catch (Exception ex2) {
        System.err.println("Failed submitting finalQuery: " + ex2.getMessage());
        ex2.printStackTrace();
      }
    } catch (Exception ex) {
      System.err.println("Failed submitting finalQuery: " + ex.getMessage());
      ex.printStackTrace();
    }
  }
}