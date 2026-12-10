package ru.ifmo.se.utils;

import java.beans.PropertyDescriptor;
import java.lang.reflect.Field;
import java.util.HashSet;
import java.util.Set;

import jakarta.enterprise.context.ApplicationScoped;

@ApplicationScoped
public class PatchManager {
    public void applyPatch(Object src, Object target) {
        Class<?> srcClass = src.getClass();
        Class<?> targetClass = target.getClass();

        Set<String> annulatedFields = new HashSet<>();
        for (Field field : srcClass.getDeclaredFields()) {
            if (field.isAnnotationPresent(SkipPatch.class)) {
                continue;
            }
            field.setAccessible(true);
            try {
                Object value = field.get(src);
                if (value != null) {
                    String fieldName = field.getName();
                    if (fieldName.contains("annulate")) {
                        if ((Boolean) value) {
                            String targetFieldName = fieldName.replace("annulate", "");
                            targetFieldName = Character.toLowerCase(targetFieldName.charAt(0)) +
                                (targetFieldName.length() > 1 ? targetFieldName.substring(1) : "");
                            new PropertyDescriptor(targetFieldName, targetClass)
                                .getWriteMethod().invoke(target, (Object) null);
                            annulatedFields.add(targetFieldName);
                        }
                    } else {
                        if (!annulatedFields.contains(fieldName)) {
                            new PropertyDescriptor(fieldName, targetClass)
                                .getWriteMethod().invoke(target, value);
                        }
                    }
                }
            } catch (Exception e) {
                throw new IllegalArgumentException(e);
            }
        }
    }
}
